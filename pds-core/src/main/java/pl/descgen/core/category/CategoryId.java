package pl.descgen.core.category;

import java.util.Objects;
import java.util.regex.Pattern;
import pl.descgen.core.common.InvalidInputException;

/**
 * Allegro category identifier (numeric today, kept as text as Allegro does).
 *
 * @param value 1 to 40 characters of letters, digits and hyphens
 */
public record CategoryId(String value) {

    private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9-]{1,40}");

    public CategoryId {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw new InvalidInputException("category id must match [A-Za-z0-9-]{1,40}: " + value);
        }
    }

    public static CategoryId of(String value) {
        return new CategoryId(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
