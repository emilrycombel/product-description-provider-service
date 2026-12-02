package pl.descgen.core.port.out;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.product.StructuredDataSummary;

/** Immutable structured-data versions. */
public interface StructuredDataRepository {

    /** Next free version number for the product (1 when none exist). */
    int nextVersion(ExternalId externalId);

    /**
     * Stores a new version. Writing a version number that already exists raises a ConflictException:
     * corrections write {@code base.version() + 1}, so of two corrections built on the same base only
     * the first succeeds and the second must reload and retry.
     */
    void save(StructuredData data);

    Optional<StructuredData> findLatest(ExternalId externalId);

    Optional<StructuredData> findVersion(ExternalId externalId, int version);

    Optional<StructuredData> findById(UUID id);

    /** Every version of the product, newest first; empty if it has none. */
    List<StructuredDataSummary> versions(ExternalId externalId);
}
