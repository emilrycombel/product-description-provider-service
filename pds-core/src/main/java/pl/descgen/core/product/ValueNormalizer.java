package pl.descgen.core.product;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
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
    /**
     * Only when the whole value is a number with an optional unit: "1.0 mm" equals "1 mm", while
     * identifiers such as "AB1.0", "AB-1.0" or "AB 1.0" keep their decimals.
     */
    private static final Pattern TRAILING_ZERO = Pattern.compile("([-+]?\\d+)\\.0+([\\p{L}%°\"]*)");

    private ValueNormalizer() {
    }

    /** Keys whose values are names, not quantities: "9.0H" as a model must not equal "9H". */
    static final Set<String> IDENTIFIER_KEYS = Set.of(FactKeys.MODEL, FactKeys.SERIES, FactKeys.SKU, FactKeys.EAN,
            FactKeys.NAME, FactKeys.COMPATIBLE_MODELS);

    /** Comparison key for a value of the given fact; identifier facts keep their numbers as written. */
    public static String normalize(String key, String value, @Nullable String unit) {
        return IDENTIFIER_KEYS.contains(key) ? normalizeText(value, unit) : normalize(value, unit);
    }

    private static String normalizeText(String value, @Nullable String unit) {
        String combined = unit == null || unit.isBlank() ? value : value + " " + unit;
        return WHITESPACE.matcher(combined.strip().toLowerCase(Locale.ROOT)).replaceAll(" ");
    }

    public static String normalize(String value, @Nullable String unit) {
        String combined = unit == null || unit.isBlank() ? value : value + " " + unit;
        String out = combined.strip().toLowerCase(Locale.ROOT);
        out = WHITESPACE.matcher(out).replaceAll(" ");
        out = DECIMAL_COMMA.matcher(out).replaceAll("$1.$2");
        out = NUMBER_SPACE_UNIT.matcher(out).replaceAll("$1");
        Matcher number = TRAILING_ZERO.matcher(out);
        if (number.matches()) {
            out = number.group(1) + number.group(2);
        }
        return out;
    }
}
