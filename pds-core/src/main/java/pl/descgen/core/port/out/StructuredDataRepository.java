package pl.descgen.core.port.out;

import java.util.Optional;
import java.util.UUID;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.product.StructuredData;

/** Immutable structured-data versions. */
public interface StructuredDataRepository {

    /** Next free version number for the product (1 when none exist). */
    int nextVersion(ExternalId externalId);

    /** Stores a new version; a version clash raises a ConflictException. */
    void save(StructuredData data);

    Optional<StructuredData> findLatest(ExternalId externalId);

    Optional<StructuredData> findVersion(ExternalId externalId, int version);

    Optional<StructuredData> findById(UUID id);
}
