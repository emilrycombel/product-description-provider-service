package pl.descgen.rest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.RawJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Free JSON parts of offers: canonical text in, parsed trees out. */
final class OfferJson {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private OfferJson() {
    }

    /** Canonical form: object keys sorted, no whitespace, so equal values compare and hash equal. */
    static @Nullable RawJson canonical(@Nullable JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        return new RawJson(MAPPER.writeValueAsString(sorted(node)));
    }

    private static Object sorted(JsonNode node) {
        if (node.isObject()) {
            Map<String, Object> out = new TreeMap<>();
            node.properties().forEach(e -> out.put(e.getKey(), sorted(e.getValue())));
            return out;
        }
        if (node.isArray()) {
            List<Object> out = new ArrayList<>();
            node.forEach(child -> out.add(sorted(child)));
            return out;
        }
        return node;
    }

    /** The current Allegro description: an object with a sections array. */
    static RawJson description(@Nullable JsonNode node) {
        if (node == null || !node.isObject() || !node.path("sections").isArray()) {
            throw new InvalidInputException("description must be the Allegro description object "
                    + "{\"sections\": [{\"items\": [...]}]}");
        }
        return new RawJson(MAPPER.writeValueAsString(sorted(node)));
    }

    /** A category as text: a string, a number, or an object with an id (as in Allegro's offer JSON). */
    static @Nullable String category(@Nullable JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isObject()) {
            return category(node.get("id"));
        }
        if (!node.isValueNode()) {
            throw new InvalidInputException("category must be text, a number or {\"id\": ...}");
        }
        return node.asString();
    }

    static @Nullable JsonNode tree(@Nullable RawJson json) {
        return json == null ? null : MAPPER.readTree(json.json());
    }
}
