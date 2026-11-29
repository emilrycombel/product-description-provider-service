package pl.descgen.core.port.out;

import java.util.Optional;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.description.Description;

/** Immutable description versions. */
public interface DescriptionRepository {

    int nextVersion(ExternalId externalId);

    void save(Description description);

    Optional<Description> findLatest(ExternalId externalId);

    Optional<Description> findVersion(ExternalId externalId, int version);
}
