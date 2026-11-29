package pl.descgen.bootstrap;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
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
            boolean hasDefault = prompts.prompts().stream().anyMatch(p -> p.stage() == stage && p.isDefault());
            if (hasDefault) {
                continue;
            }
            String name = "default-" + stage.name().toLowerCase(Locale.ROOT);
            if (prompts.prompts().stream().map(Prompt::name).anyMatch(name::equals)) {
                prompts.makeDefault(name);
            } else {
                prompts.create(name, stage, true, read(stage));
            }
            LOG.info("seeded default prompt {} for stage {}", name, stage);
        }
    }

    static String read(LlmStage stage) {
        String path = "prompts/" + stage.name().toLowerCase(Locale.ROOT) + ".md";
        try (InputStream in = DefaultPromptSeeder.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("missing classpath resource " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
