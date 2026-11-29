package pl.descgen.core.port.in;

import java.util.List;
import java.util.UUID;
import pl.descgen.core.template.CollectionTemplate;

/** Collection template inspection and retirement. */
public interface TemplateAdministration {

    List<CollectionTemplate> templates(int limit, int offset);

    CollectionTemplate template(UUID id);

    CollectionTemplate retire(UUID id);
}
