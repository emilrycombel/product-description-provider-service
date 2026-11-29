package pl.descgen.core.llm;

import java.util.Objects;
import pl.descgen.core.common.InvalidInputException;

/**
 * A secret. {@link #toString()} never reveals it, so it cannot leak through logs or records.
 *
 * @param value the raw key
 */
public record ApiKey(String value) {

    public ApiKey {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) {
            throw new InvalidInputException("API key must not be blank");
        }
    }

    @Override
    public String toString() {
        return "ApiKey[****]";
    }
}
