package pl.descgen.core.common;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The caller's identifier for a product. Everything the service stores is keyed by it.
 *
 * @param value 1 to 128 characters of letters, digits, dot, underscore, colon or hyphen
 */
public record ExternalId(String value) {

    /** Dots-only ids ("." and "..") are refused: path normalisation would change the URLs built from them. */
    private static final Pattern FORMAT = Pattern.compile("(?!\\.+$)[A-Za-z0-9._:-]{1,128}");

    public ExternalId {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw new InvalidInputException("externalId must match [A-Za-z0-9._:-]{1,128} and not be only dots");
        }
    }

    public static ExternalId of(String value) {
        return new ExternalId(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
