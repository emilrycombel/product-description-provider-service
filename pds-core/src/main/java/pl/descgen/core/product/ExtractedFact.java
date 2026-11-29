package pl.descgen.core.product;

import java.util.Objects;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;

/**
 * One value read by a model from one source, before merging.
 *
 * @param key        canonical key, see {@link FactKeys}
 * @param value      value as written (model names and trademarks keep their spelling)
 * @param unit       unit when separate from the value
 * @param subject    PRODUCT or CONTEXT
 * @param provenance where it was read
 * @param confidence 0.0 to 1.0
 */
public record ExtractedFact(String key, String value, @Nullable String unit, FactSubject subject,
        Provenance provenance, double confidence) {

    public ExtractedFact {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        if (key.isBlank() || value.isBlank()) {
            throw new InvalidInputException("fact key and value must not be blank");
        }
        if (!(confidence >= 0.0 && confidence <= 1.0)) { // also rejects NaN
            throw new InvalidInputException("confidence must be between 0 and 1");
        }
        key = key.strip();
        value = value.strip();
    }
}
