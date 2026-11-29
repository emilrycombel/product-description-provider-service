package pl.descgen.core.port.out;

import java.time.Instant;
import pl.descgen.core.common.ExternalId;

/** Product roots. */
public interface ProductRepository {

    void ensureExists(ExternalId externalId, Instant now);

    boolean exists(ExternalId externalId);
}
