package pl.descgen.core.common;

import java.util.Objects;

/**
 * A JSON value the core stores and forwards without reading it. Adapters create it in canonical form
 * (object keys sorted, no insignificant whitespace), so equal values have equal text and hash equally.
 *
 * @param json the JSON text
 */
public record RawJson(String json) {

    public RawJson {
        Objects.requireNonNull(json, "json");
        if (json.isBlank()) {
            throw new InvalidInputException("JSON value must not be blank");
        }
    }

    /** Characters of the JSON text. */
    public int length() {
        return json.length();
    }

    @Override
    public String toString() {
        return json;
    }
}
