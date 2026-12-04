package pl.descgen.core.prompt;

import java.time.Instant;
import java.util.UUID;
import pl.descgen.core.common.InvalidInputException;

/**
 * Immutable text of a prompt. Descriptions record the version they were generated with.
 *
 * @param id         identifier
 * @param promptId   owning prompt
 * @param promptName owning prompt's name
 * @param version    1, 2, 3, ...
 * @param body       the prompt text
 * @param createdAt  creation time
 */
public record PromptVersion(UUID id, UUID promptId, String promptName, int version, String body, Instant createdAt) {

    static final int MAX_BODY_CHARS = 100_000;

    public PromptVersion {
        requireValidBody(body);
    }

    /** The check every stored version passes: 1 to {@value #MAX_BODY_CHARS} characters, not blank. */
    public static void requireValidBody(String body) {
        if (body.isBlank() || body.length() > MAX_BODY_CHARS) {
            throw new InvalidInputException("prompt body must be 1 to " + MAX_BODY_CHARS + " characters");
        }
    }

    /** Short reference such as {@code default-description@7}. */
    public String label() {
        return promptName + "@" + version;
    }
}
