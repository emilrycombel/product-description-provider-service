package pl.descgen.persistence;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.List;
import java.util.Map;
import org.jooq.JSONB;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.job.JobRequest;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * JSON mapping of domain records stored in JSONB columns. Sealed types get a {@code kind}
 * discriminator through mix-ins, so the domain stays free of Jackson annotations.
 */
final class PersistenceJson {

    private final JsonMapper mapper = JsonMapper.builder()
            .addMixIn(DescriptionItem.class, DescriptionItemMixin.class)
            .addMixIn(JobRequest.class, JobRequestMixin.class)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    /** Type discriminator for description items. */
    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
    @JsonSubTypes({
        @JsonSubTypes.Type(value = DescriptionItem.Text.class, name = "TEXT"),
        @JsonSubTypes.Type(value = DescriptionItem.Image.class, name = "IMAGE")
    })
    interface DescriptionItemMixin {
    }

    /** Type discriminator for job requests. */
    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
    @JsonSubTypes({
        @JsonSubTypes.Type(value = JobRequest.Extraction.class, name = "EXTRACTION"),
        @JsonSubTypes.Type(value = JobRequest.GenerateDescription.class, name = "GENERATE_DESCRIPTION"),
        @JsonSubTypes.Type(value = JobRequest.ImportCategories.class, name = "IMPORT_CATEGORIES"),
        @JsonSubTypes.Type(value = JobRequest.AuditOffer.class, name = "AUDIT_OFFER"),
        @JsonSubTypes.Type(value = JobRequest.OptimizeOffer.class, name = "OPTIMIZE_OFFER")
    })
    interface JobRequestMixin {
    }

    JSONB write(Object value) {
        return JSONB.valueOf(mapper.writeValueAsString(value));
    }

    <T> T read(JSONB json, Class<T> type) {
        return mapper.readValue(json.data(), type);
    }

    <T> T read(JSONB json, TypeReference<T> type) {
        return mapper.readValue(json.data(), type);
    }

    <T> List<T> readList(JSONB json, Class<T> element) {
        return mapper.readValue(json.data(), mapper.getTypeFactory().constructCollectionType(List.class, element));
    }

    Map<String, String> readStringMap(JSONB json) {
        return mapper.readValue(json.data(), new TypeReference<Map<String, String>>() { });
    }
}
