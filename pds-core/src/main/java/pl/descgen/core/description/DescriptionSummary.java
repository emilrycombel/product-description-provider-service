package pl.descgen.core.description;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One description version in a product's history, without its sections.
 *
 * @param version               version number
 * @param createdAt             when it was generated
 * @param title                 offer title
 * @param language              language tag
 * @param structuredDataVersion structured-data version it describes
 * @param promptLabel           prompt version used, e.g. {@code default-description@1}
 * @param templateId            collection template it came from or created, null if none
 */
public record DescriptionSummary(int version, Instant createdAt, String title, String language,
        int structuredDataVersion, String promptLabel, @Nullable UUID templateId) {

    /** The summary of a loaded version. */
    public static DescriptionSummary of(Description d) {
        return new DescriptionSummary(d.version(), d.createdAt(), d.title(), d.language(), d.structuredDataVersion(),
                d.promptLabel(), d.templateId());
    }
}
