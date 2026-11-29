package pl.descgen.core.port.out;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pl.descgen.core.template.CollectionTemplate;

/** Collection templates. */
public interface TemplateRepository {

    /** Newest non-retired template for the fingerprint. */
    Optional<CollectionTemplate> findActive(String fingerprint);

    int nextVersion(String fingerprint);

    void save(CollectionTemplate template);

    Optional<CollectionTemplate> find(UUID id);

    List<CollectionTemplate> list(int limit, int offset);
}
