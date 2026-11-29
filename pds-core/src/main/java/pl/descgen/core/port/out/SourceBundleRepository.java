package pl.descgen.core.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.product.SourceBundle;

/** Raw supplier input, stored as received. */
public interface SourceBundleRepository {

    void save(UUID id, ExternalId externalId, List<SourceBundle> sources, String requestHash, Instant receivedAt);

    List<SourceBundle> find(UUID id);
}
