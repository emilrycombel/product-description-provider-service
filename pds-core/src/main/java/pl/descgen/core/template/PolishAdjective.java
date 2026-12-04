package pl.descgen.core.template;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The forms of a Polish adjective such as a colour ("czarny", "w kolorze czarnym", "czarne etui"),
 * so a template can keep the grammatical form and fill it with a sibling's colour ("białym").
 *
 * <p>Forms are named by their hard-stem ending (czarn-y, -a, -e, -ego, -ej, -emu, -ym, -ą, -ych,
 * -ymi). Soft stems after k or g (niebiesk-i) use the matching soft ending, so "e" names both
 * "czarne" and "niebieskie". Only single words of Polish letters ending in a consonant and -y, or
 * in -ki or -gi, are handled, so supplier English ("navy", "grey") and indeclinable "khaki" stay
 * plain values. The virile plural (czarni) is not handled, since its stem changes.
 */
final class PolishAdjective {

    /** Form names, in the order they are tried. */
    static final List<String> FORMS = List.of("y", "a", "e", "ego", "ej", "emu", "ym", "ą", "ych", "ymi");
    private static final Map<String, String> SOFT = Map.of("y", "i", "a", "a", "e", "ie", "ego", "iego",
            "ej", "iej", "emu", "iemu", "ym", "im", "ą", "ą", "ych", "ich", "ymi", "imi");
    /** Lower-case Polish letters only: no q, v or x, which Polish words do not use. */
    private static final Pattern WORD = Pattern.compile("[a-pr-uwyząćęłńóśźż]+");
    private static final Set<String> INDECLINABLE = Set.of("khaki");
    private static final String VOWELS = "aeiouyąęó";
    private static final int MIN_LENGTH = 4;

    private final String stem;
    private final boolean soft;

    private PolishAdjective(String stem, boolean soft) {
        this.stem = stem;
        this.soft = soft;
    }

    /** The adjective a value is, if it is one word ending in -y, -ki or -gi. */
    static Optional<PolishAdjective> of(String value) {
        String word = value.strip().toLowerCase(Locale.ROOT);
        if (word.length() < MIN_LENGTH || !WORD.matcher(word).matches() || INDECLINABLE.contains(word)) {
            return Optional.empty();
        }
        if (word.endsWith("y") && VOWELS.indexOf(word.charAt(word.length() - 2)) < 0) {
            return Optional.of(new PolishAdjective(word.substring(0, word.length() - 1), false));
        }
        if (word.endsWith("ki") || word.endsWith("gi")) {
            return Optional.of(new PolishAdjective(word.substring(0, word.length() - 1), true));
        }
        return Optional.empty();
    }

    /** The lower-case stem every form starts with. */
    String stem() {
        return stem;
    }

    /** The word for a form name from {@link #FORMS}. */
    String form(String name) {
        return stem + (soft ? SOFT.get(name) : name);
    }

    /** The form name of a lower-case word, if it is one of this adjective's forms. */
    Optional<String> formOf(String word) {
        for (String name : FORMS) {
            if (form(name).equals(word)) {
                return Optional.of(name);
            }
        }
        return Optional.empty();
    }
}
