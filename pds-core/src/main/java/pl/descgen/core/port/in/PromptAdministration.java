package pl.descgen.core.port.in;

import java.util.List;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.prompt.EffectivePrompt;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptVersion;

/** Prompts, versions and category assignments. */
public interface PromptAdministration {

    List<Prompt> prompts();

    /** Creates a prompt with its first version. */
    PromptVersion create(String name, LlmStage stage, boolean isDefault, String body);

    PromptVersion addVersion(String name, String body);

    List<PromptVersion> versions(String name);

    PromptVersion version(String name, int version);

    void makeDefault(String name);

    void assign(CategoryId categoryId, String promptName);

    void unassign(CategoryId categoryId);

    EffectivePrompt effective(CategoryId categoryId);
}
