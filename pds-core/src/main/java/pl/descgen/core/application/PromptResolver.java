package pl.descgen.core.application;

import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.category.NearestAncestor;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.out.CategoryRepository;
import pl.descgen.core.port.out.PromptRepository;
import pl.descgen.core.prompt.EffectivePrompt;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptVersion;

/**
 * Description prompts: nearest category assignment on the ancestor chain, else the default.
 * A category prompt replaces the default in full. Other stages always use their default.
 */
public final class PromptResolver {

    private final PromptRepository prompts;
    private final CategoryRepository categories;

    public PromptResolver(PromptRepository prompts, CategoryRepository categories) {
        this.prompts = prompts;
        this.categories = categories;
    }

    public EffectivePrompt resolve(LlmStage stage, @Nullable CategoryId categoryId) {
        List<CategoryId> chain = stage == LlmStage.DESCRIPTION && categoryId != null
                ? categories.chain(categoryId)
                : List.of();
        Optional<NearestAncestor.Match<Prompt>> match = NearestAncestor.find(chain, prompts::findAssigned);
        if (match.isPresent()) {
            return new EffectivePrompt(latest(match.get().value()), match.get().foundAt(),
                    chain.subList(0, match.get().depth() + 1));
        }
        Prompt fallback = prompts.findDefault(stage)
                .orElseThrow(() -> new NotFoundException("default prompt for stage", stage.name()));
        return new EffectivePrompt(latest(fallback), null, chain);
    }

    private PromptVersion latest(Prompt prompt) {
        return prompts.latestVersion(prompt.id())
                .orElseThrow(() -> new NotFoundException("version of prompt", prompt.name()));
    }
}
