package pl.descgen.core.port.out;

import java.util.List;
import java.util.Optional;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.description.Description;
import pl.descgen.core.description.DescriptionSummary;

/** Immutable description versions. */
public interface DescriptionRepository {

    int nextVersion(ExternalId externalId);

    void save(Description description);

    Optional<Description> findLatest(ExternalId externalId);

    Optional<Description> findVersion(ExternalId externalId, int version);

    /** Every version of the product's description, newest first; empty if it has none. */
    List<DescriptionSummary> versions(ExternalId externalId);
}
