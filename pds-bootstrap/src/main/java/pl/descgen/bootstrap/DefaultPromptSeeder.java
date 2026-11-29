package pl.descgen.bootstrap;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.in.PromptAdministration;
import pl.descgen.core.prompt.Prompt;

/**
 * Creates a default prompt per stage from {@code classpath:prompts/<stage>.md} when none exists.
 * Existing prompts are never touched, so edits made in the UI survive restarts.
 */
@Component
public class DefaultPromptSeeder implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultPromptSeeder.class);

    private final PromptAdministration prompts;

    public DefaultPromptSeeder(PromptAdministration prompts) {
        this.prompts = prompts;
    }

    @Override
    public void run(ApplicationArguments args) {
        for (LlmStage stage : LlmStage.values()) {
            try {
                seed(stage);
            } catch (ConflictException e) {
                // another instance seeded the same stage between our read and our write
                if (!hasUsableDefault(stage)) {
                    throw e;
                }
            }
        }
    }

    private void seed(LlmStage stage) {
        Optional<Prompt> current = defaultFor(stage);
        if (current.isPresent()) {
            repairIfVersionless(current.get(), stage);
            return;
        }
        String name = "default-" + stage.name().toLowerCase(Locale.ROOT);
        if (prompts.prompts().stream().map(Prompt::name).anyMatch(name::equals)) {
            prompts.makeDefault(name);
            repairIfVersionless(defaultFor(stage).orElseThrow(), stage);
        } else {
            prompts.create(name, stage, true, read(stage));
        }
        LOG.info("seeded default prompt {} for stage {}", name, stage);
    }

    /** A crash between storing a prompt and its first version leaves a default that cannot be used. */
    private void repairIfVersionless(Prompt prompt, LlmStage stage) {
        if (prompts.versions(prompt.name()).isEmpty()) {
            prompts.addVersion(prompt.name(), read(stage));
            LOG.warn("default prompt {} had no version; stored the shipped text as version 1", prompt.name());
        }
    }

    private Optional<Prompt> defaultFor(LlmStage stage) {
        return prompts.prompts().stream().filter(p -> p.stage() == stage && p.isDefault()).findFirst();
    }

    private boolean hasUsableDefault(LlmStage stage) {
        return defaultFor(stage).filter(p -> !prompts.versions(p.name()).isEmpty()).isPresent();
    }

    static String read(LlmStage stage) {
        String path = "prompts/" + stage.name().toLowerCase(Locale.ROOT) + ".md";
        try (InputStream in = DefaultPromptSeeder.class.getResourceAsStream("/" + path)) {
            if (in == null) {
                throw new IllegalStateException("missing classpath resource " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
