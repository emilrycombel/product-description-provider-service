package pl.descgen.core.port.in;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.prompt.EffectivePrompt;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptBundle;
import pl.descgen.core.prompt.PromptImportReport;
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

    /** Every prompt with all its versions and category assignments, by name. */
    List<PromptBundle> export();

    /** Writes {@link #export()} in the prompt file format. */
    void exportTo(OutputStream out);

    /**
     * Adds what the bundles bring: missing prompts, versions whose text the prompt does not have
     * (and the file's current text as the newest version), defaults for stages that have none, and
     * prompts for categories that have none. Nothing is deleted or replaced: a file that would make
     * another prompt a stage's default, or move a category to another prompt, is refused. Everything
     * is checked before anything is written.
     */
    PromptImportReport importPrompts(List<PromptBundle> bundles);

    /** Reads a prompt file and imports it. */
    PromptImportReport importFrom(InputStream in);
}
