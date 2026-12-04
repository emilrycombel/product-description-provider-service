package pl.descgen.core.prompt;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.llm.LlmStage;

/**
 * A prompt as it travels in an export file: its versions oldest first and the categories it is
 * assigned to.
 *
 * @param name       prompt name
 * @param stage      stage it is written for
 * @param isDefault  whether it is the default of its stage
 * @param versions   versions, oldest first; the last is the current one
 * @param categories categories it is assigned to
 */
public record PromptBundle(String name, LlmStage stage, boolean isDefault, List<Version> versions,
        List<CategoryId> categories) {

    public PromptBundle {
        versions = List.copyOf(versions);
        categories = List.copyOf(categories);
    }

    /**
     * One version in a file. Only the body is needed to import it; the number and time are kept
     * for reading the file.
     *
     * @param version   number in the source service
     * @param body      prompt text
     * @param createdAt when it was written, if known
     */
    public record Version(int version, String body, @Nullable Instant createdAt) {
    }
}
