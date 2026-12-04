package pl.descgen.core.port.out;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptVersion;

/** Prompts, their versions and category assignments. */
public interface PromptRepository {

    List<Prompt> list();

    Optional<Prompt> findByName(String name);

    Optional<Prompt> findDefault(LlmStage stage);

    /** Saves a prompt; making it the default clears the previous default of its stage. */
    void save(Prompt prompt);

    Optional<PromptVersion> latestVersion(UUID promptId);

    Optional<PromptVersion> findVersion(UUID promptVersionId);

    List<PromptVersion> versions(UUID promptId);

    /**
     * Stores a new version. A version number that already exists for the prompt raises a
     * ConflictException, so of two concurrent edits the second fails and can be retried.
     */
    void saveVersion(PromptVersion version);

    /** Prompt assigned directly to the category (not inherited). */
    Optional<Prompt> findAssigned(CategoryId categoryId);

    void assign(CategoryId categoryId, UUID promptId);

    void unassign(CategoryId categoryId);

    /** Every category assignment: category to prompt id. */
    Map<CategoryId, UUID> assignments();
}
