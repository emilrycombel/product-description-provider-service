package pl.descgen.core.description;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ExternalId;

/**
 * One immutable version of a product description.
 *
 * @param id                    identifier
 * @param externalId            product
 * @param version               1, 2, 3, ...
 * @param language              BCP 47 tag, {@code pl-PL} for now
 * @param structuredDataId      structured-data version it was generated from
 * @param structuredDataVersion that version's number
 * @param structuredDataHash    that version's content hash
 * @param promptVersionId       prompt version used
 * @param promptLabel           prompt label, e.g. {@code default-description@7}
 * @param templateId            collection template used or created, if any
 * @param title                 offer title
 * @param sections              sections
 * @param gpsr                  safety information
 * @param warnings              model and service warnings
 * @param generation            models used and flags
 * @param createdAt             creation time
 */
public record Description(UUID id, ExternalId externalId, int version, String language, UUID structuredDataId,
        int structuredDataVersion, String structuredDataHash, UUID promptVersionId, String promptLabel,
        @Nullable UUID templateId, String title, List<DescriptionSection> sections, Gpsr gpsr, List<String> warnings,
        GenerationInfo generation, Instant createdAt) {

    public Description {
        sections = List.copyOf(sections);
        warnings = List.copyOf(warnings);
    }

    public int titleLength() {
        return title.codePointCount(0, title.length());
    }

    public Description withSections(UUID newId, int newVersion, List<DescriptionSection> newSections, Instant now) {
        return new Description(newId, externalId, newVersion, language, structuredDataId, structuredDataVersion,
                structuredDataHash, promptVersionId, promptLabel, templateId, title, newSections, gpsr, warnings,
                generation, now);
    }
}
