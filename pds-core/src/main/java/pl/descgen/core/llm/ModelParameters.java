package pl.descgen.core.llm;

import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;

/**
 * Sampling and retry settings of a model.
 *
 * @param temperature     0.0 to 2.0, or null for the server default
 * @param maxOutputTokens upper bound on generated tokens, or null for the server default
 * @param maxRetries      retries inside one call for transport errors, 0 to 5
 */
public record ModelParameters(@Nullable Double temperature, @Nullable Integer maxOutputTokens, int maxRetries) {

    public static final ModelParameters DEFAULT = new ModelParameters(0.2, null, 1);

    public ModelParameters {
        // written so that NaN fails too: every comparison with NaN is false
        if (temperature != null && !(temperature >= 0.0 && temperature <= 2.0)) {
            throw new InvalidInputException("temperature must be between 0.0 and 2.0");
        }
        if (maxOutputTokens != null && (maxOutputTokens < 64 || maxOutputTokens > 200_000)) {
            throw new InvalidInputException("maxOutputTokens must be between 64 and 200000");
        }
        if (maxRetries < 0 || maxRetries > 5) {
            throw new InvalidInputException("maxRetries must be between 0 and 5");
        }
    }
}
