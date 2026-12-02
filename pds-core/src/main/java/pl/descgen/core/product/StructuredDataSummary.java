package pl.descgen.core.product;

import java.time.Instant;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryId;

/**
 * One structured-data version in a product's history, without its facts.
 *
 * @param version    version number
 * @param createdAt  when it was written
 * @param categoryId category at that version, null if none
 * @param facts      number of facts
 * @param conflicts  number of conflicts
 * @param warnings   number of warnings
 */
public record StructuredDataSummary(int version, Instant createdAt, @Nullable CategoryId categoryId, int facts,
        int conflicts, int warnings) {

    /** The summary of a loaded version. */
    public static StructuredDataSummary of(StructuredData data) {
        return new StructuredDataSummary(data.version(), data.createdAt(), data.categoryId(), data.facts().size(),
                data.conflicts().size(), data.warnings().size());
    }
}
