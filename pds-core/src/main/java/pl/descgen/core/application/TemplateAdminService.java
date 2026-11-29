package pl.descgen.core.application;

import java.util.List;
import java.util.UUID;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.port.in.TemplateAdministration;
import pl.descgen.core.port.out.TemplateRepository;
import pl.descgen.core.template.CollectionTemplate;

/** Template inspection and retirement. */
public final class TemplateAdminService implements TemplateAdministration {

    static final int MAX_PAGE = 200;

    private final TemplateRepository templates;

    public TemplateAdminService(TemplateRepository templates) {
        this.templates = templates;
    }

    @Override
    public List<CollectionTemplate> templates(int limit, int offset) {
        if (limit < 1 || limit > MAX_PAGE || offset < 0) {
            throw new InvalidInputException("limit must be 1 to " + MAX_PAGE + " and offset non-negative");
        }
        return templates.list(limit, offset);
    }

    @Override
    public CollectionTemplate template(UUID id) {
        return templates.find(id).orElseThrow(() -> new NotFoundException("template", id.toString()));
    }

    @Override
    public CollectionTemplate retire(UUID id) {
        CollectionTemplate retired = template(id).retire();
        templates.save(retired);
        return retired;
    }
}
