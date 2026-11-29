package pl.descgen.core.prompt;

import java.util.UUID;
import pl.descgen.core.common.Names;
import pl.descgen.core.llm.LlmStage;

/**
 * A named prompt for one stage. Its text lives in {@link PromptVersion}s.
 *
 * @param id        identifier
 * @param name      unique name
 * @param stage     stage it is written for
 * @param isDefault the stage's default (at most one per stage)
 */
public record Prompt(UUID id, String name, LlmStage stage, boolean isDefault) {

    public Prompt {
        Names.requireValid("prompt", name);
    }
}
