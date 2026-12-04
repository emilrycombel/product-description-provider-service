package pl.descgen.core.template;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A pieces-in-package value as a count: "2", or a number with its unit ("2 szt.", "3 sztuki", "2-pak"). */
final class PieceCount {

    /** Units that make a number a pieces count, without the number. */
    static final String UNIT = "(?i:\\s?-?(?:sztuki|sztuka|sztuk|szt|pak|pack|pcs)(?!\\p{L}))";
    private static final Pattern VALUE = Pattern.compile("([1-9]\\d{0,3})(?:" + UNIT + "\\.?)?");

    private PieceCount() {
    }

    /** The count of a stored value, or empty when the value is not a count such as "zestaw". */
    static Optional<String> of(String value) {
        Matcher m = VALUE.matcher(value.strip());
        return m.matches() ? Optional.of(m.group(1)) : Optional.empty();
    }
}
