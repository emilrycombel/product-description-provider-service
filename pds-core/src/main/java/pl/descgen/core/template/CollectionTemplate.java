package pl.descgen.core.template;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.description.Gpsr;

/**
 * A description with {@code {{key}}} placeholders, shared by a collection of products.
 *
 * @param id                  identifier
 * @param fingerprint         collection fingerprint
 * @param version             1, 2, ... per fingerprint
 * @param categoryId          category of the collection
 * @param promptVersionId     prompt version the source description used
 * @param titleTemplate       title with placeholders
 * @param sections            sections with placeholders in text items
 * @param gpsr                safety information (shared)
 * @param placeholderKeys     variant keys that occur as placeholders
 * @param sourceDescriptionId description it was made from
 * @param retired             retired templates are never used again
 * @param createdAt           creation time
 */
public record CollectionTemplate(UUID id, String fingerprint, int version, CategoryId categoryId,
        UUID promptVersionId, String titleTemplate, List<DescriptionSection> sections, Gpsr gpsr,
        Set<String> placeholderKeys, UUID sourceDescriptionId, boolean retired, Instant createdAt) {

    public CollectionTemplate {
        sections = List.copyOf(sections);
        placeholderKeys = Set.copyOf(placeholderKeys);
    }

    public CollectionTemplate retire() {
        return new CollectionTemplate(id, fingerprint, version, categoryId, promptVersionId, titleTemplate, sections,
                gpsr, placeholderKeys, sourceDescriptionId, true, createdAt);
    }
}
