package pl.descgen.llm;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryChoice;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.description.Gpsr;
import pl.descgen.core.description.SectionKind;
import pl.descgen.core.extraction.ImageReading;
import pl.descgen.core.extraction.ProductIdentity;
import pl.descgen.core.product.ExtractedFact;
import pl.descgen.core.product.FactSubject;
import pl.descgen.core.product.ImageAnalysis;
import pl.descgen.core.product.ImageRole;
import pl.descgen.core.product.Provenance;
import pl.descgen.core.product.SourceField;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Parses model answers. Tolerates code fences and stray text around the JSON, unknown fields and
 * missing optional fields; unparsable output is a transient failure (a new sample usually works).
 */
final class ModelOutput {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final double DEFAULT_CONFIDENCE = 0.7;

    private ModelOutput() {
    }

    static JsonNode parse(@Nullable String text) {
        if (text == null || text.isBlank()) {
            throw new TransientFailureException("model returned an empty answer");
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new TransientFailureException("model answer contains no JSON object");
        }
        try {
            return MAPPER.readTree(text.substring(start, end + 1));
        } catch (JacksonException e) {
            throw new TransientFailureException("model answer is not valid JSON: " + e.getOriginalMessage(), e);
        }
    }

    static String json(Object value) {
        return MAPPER.writeValueAsString(value);
    }

    static @Nullable String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = scalar(value, field).strip();
        return text.isEmpty() ? null : text;
    }

    /** Text of a scalar; an object or array where text belongs is an unusable answer, worth a new sample. */
    static String scalar(JsonNode value, String field) {
        if (!value.isValueNode()) {
            throw new TransientFailureException("model answer has " + value.getNodeType().name()
                    .toLowerCase(Locale.ROOT) + " where text belongs (" + field + ")");
        }
        return value.asString();
    }

    static List<String> strings(JsonNode node, String field) {
        List<String> out = new ArrayList<>();
        JsonNode array = node.get(field);
        if (array != null && array.isArray()) {
            array.forEach(v -> {
                String s = scalar(v, field).strip();
                if (!s.isEmpty()) {
                    out.add(s);
                }
            });
        }
        return out;
    }

    private static double confidence(JsonNode node) {
        JsonNode value = node.get("confidence");
        if (value == null || !value.isNumber()) {
            return DEFAULT_CONFIDENCE;
        }
        return Math.max(0.0, Math.min(1.0, value.asDouble()));
    }

    static <E extends Enum<E>> E enumValue(JsonNode node, String field, Class<E> type, E fallback) {
        String raw = text(node, field);
        if (raw == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    static ProductIdentity identity(JsonNode root) {
        String type = text(root, "productType");
        if (type == null) {
            throw new TransientFailureException("model did not name a productType");
        }
        return new ProductIdentity(type, text(root, "brand"), text(root, "series"),
                strings(root, "categoryKeywordsPl"));
    }

    /** Facts with provenance built by {@code provenance} from each fact's optional snippet. */
    static List<ExtractedFact> facts(JsonNode root, Function<@Nullable String, Provenance> provenance) {
        List<ExtractedFact> out = new ArrayList<>();
        JsonNode facts = root.get("facts");
        if (facts == null || !facts.isArray()) {
            return out;
        }
        for (JsonNode f : facts) {
            String key = text(f, "key");
            String value = text(f, "value");
            if (key == null || value == null) {
                continue;
            }
            out.add(new ExtractedFact(key, value, text(f, "unit"),
                    enumValue(f, "subject", FactSubject.class, FactSubject.PRODUCT),
                    provenance.apply(text(f, "snippet")), confidence(f)));
        }
        return out;
    }

    static ImageReading imageReading(JsonNode root, String supplierId, String imageId) {
        ImageAnalysis analysis = new ImageAnalysis(enumValue(root, "role", ImageRole.class, ImageRole.PRODUCT_ONLY),
                strings(root, "depicts"));
        List<ExtractedFact> facts = facts(root,
                snippet -> new Provenance(supplierId, SourceField.IMAGE, imageId, snippet, null));
        return new ImageReading(analysis, facts);
    }

    static CategoryChoice categoryChoice(JsonNode root) {
        String id = text(root, "categoryId");
        CategoryId categoryId = null;
        if (id != null && id.matches("[A-Za-z0-9-]{1,40}")) {
            categoryId = CategoryId.of(id);
        }
        String reason = Optional.ofNullable(text(root, "reason")).orElse("");
        return new CategoryChoice(categoryId, confidence(root), reason);
    }

    static List<String> polished(JsonNode root) {
        List<String> out = new ArrayList<>();
        JsonNode texts = root.get("texts");
        if (texts != null && texts.isArray()) {
            texts.forEach(t -> out.add(scalar(t, "texts")));
        }
        return out;
    }

    static DescriptionDraft description(JsonNode root) {
        String title = Optional.ofNullable(text(root, "title")).orElse("");
        JsonNode description = root.get("description");
        JsonNode sections = description == null ? null : description.get("sections");
        JsonNode metas = root.get("section_meta");
        List<DescriptionSection> out = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        if (sections != null && sections.isArray()) {
            for (int i = 0; i < sections.size(); i++) {
                JsonNode meta = metas != null && metas.isArray() && i < metas.size() ? metas.get(i) : null;
                out.add(section(sections.get(i), meta, i, keys));
            }
        }
        return new DescriptionDraft(title, out, gpsr(root.get("gpsr")), strings(root, "validation_warnings"));
    }

    private static DescriptionSection section(JsonNode section, @Nullable JsonNode meta, int index,
            Set<String> usedKeys) {
        List<DescriptionItem> items = new ArrayList<>();
        JsonNode array = section.get("items");
        if (array != null && array.isArray()) {
            for (JsonNode item : array) {
                if ("IMAGE".equalsIgnoreCase(text(item, "type"))) {
                    String imageId = Optional.ofNullable(text(item, "image_id")).orElse(text(item, "url"));
                    items.add(new DescriptionItem.Image(imageId == null ? "missing-image-id" : imageId));
                } else {
                    items.add(new DescriptionItem.Text(Optional.ofNullable(text(item, "content")).orElse("")));
                }
            }
        }
        SectionKind fallbackKind = index == 0 ? SectionKind.INTRO : index == 1 ? SectionKind.FEATURES
                : SectionKind.FEATURE;
        SectionKind kind = meta == null ? fallbackKind : enumValue(meta, "kind", SectionKind.class, fallbackKind);
        String key = uniqueKey(meta == null ? null : text(meta, "section_key"), index, usedKeys);
        String featureKey = meta == null ? null : text(meta, "feature_key");
        List<String> sourceFacts = meta == null ? List.of() : strings(meta, "source_facts");
        return new DescriptionSection(key, kind, featureKey, items, sourceFacts);
    }

    static String uniqueKey(@Nullable String raw, int index, Set<String> used) {
        String base = raw == null ? "" : raw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-")
                .replaceAll("^[^a-z0-9]+|[^a-z0-9]+$", "");
        if (base.isEmpty()) {
            base = "section-" + (index + 1);
        }
        if (base.length() > 70) {
            base = base.substring(0, 70);
        }
        String key = base;
        int suffix = 2;
        while (!used.add(key)) {
            key = base + "-" + suffix;
            suffix++;
        }
        return key;
    }

    private static Gpsr gpsr(@Nullable JsonNode node) {
        if (node == null || !node.isObject()) {
            return new Gpsr(List.of(), List.of(), "", null, null, Gpsr.VerificationStatus.INSUFFICIENT_DATA);
        }
        return new Gpsr(strings(node, "confirmed_warnings"), strings(node, "suggested_precautions"),
                Optional.ofNullable(text(node, "safety_information_pl")).orElse(""), party(node.get("manufacturer")),
                party(node.get("responsible_person_eu")),
                enumValue(node, "verification_status", Gpsr.VerificationStatus.class,
                        Gpsr.VerificationStatus.REQUIRES_REVIEW));
    }

    private static Gpsr.@Nullable Party party(@Nullable JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        String name = text(node, "name");
        return name == null ? null : new Gpsr.Party(name, text(node, "address"), text(node, "contact"));
    }
}
