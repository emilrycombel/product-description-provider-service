package pl.descgen.core.product;

import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Comparison form of a value: "0,33 mm", "0.33mm" and value "0.33" with unit "mm" all normalise to
 * "0.33mm". Only used to decide whether two values are the same; the original spelling is kept.
 */
public final class ValueNormalizer {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern DECIMAL_COMMA = Pattern.compile("(\\d),(\\d)");
    private static final Pattern NUMBER_SPACE_UNIT = Pattern.compile("(\\d)\\s+(?=[\\p{L}%°\"])");
    /** Only numbers, not identifiers: "1.0 mm" equals "1 mm", but model "AB1.0" stays distinct from "AB1". */
    private static final Pattern TRAILING_ZERO = Pattern.compile("(?<![\\p{L}\\d.])(\\d+)\\.0+(?!\\d)");

    private ValueNormalizer() {
    }

    public static String normalize(String value, @Nullable String unit) {
        String combined = unit == null || unit.isBlank() ? value : value + " " + unit;
        String out = combined.strip().toLowerCase(Locale.ROOT);
        out = WHITESPACE.matcher(out).replaceAll(" ");
        out = DECIMAL_COMMA.matcher(out).replaceAll("$1.$2");
        out = NUMBER_SPACE_UNIT.matcher(out).replaceAll("$1");
        out = TRAILING_ZERO.matcher(out).replaceAll("$1");
        return out;
    }
}
