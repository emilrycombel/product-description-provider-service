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
 * "czarne" and "niebieskie". Only Polish colour words are handled: a known colour adjective, the
 * same with "jasno"/"ciemno" in front (jasnoszary), or a regular "-owy" adjective (lawendowy).
 * Supplier English ("Burgundy", "navy") and indeclinable "khaki" stay plain values, since a
 * suffix alone cannot tell "burgundy" from a Polish word. The virile plural (czarni) is not
 * handled, since its stem changes.
 */
final class PolishAdjective {

    /** Form names, in the order they are tried. */
    static final List<String> FORMS = List.of("y", "a", "e", "ego", "ej", "emu", "ym", "ą", "ych", "ymi");
    private static final Map<String, String> SOFT = Map.of("y", "i", "a", "a", "e", "ie", "ego", "iego",
            "ej", "iej", "emu", "iemu", "ym", "im", "ą", "ą", "ych", "ich", "ymi", "imi");
    /** Lower-case Polish letters only: no q, v or x, which Polish words do not use. */
    private static final Pattern WORD = Pattern.compile("[a-pr-uwyząćęłńóśźż]+");
    /** Polish colour adjectives in the base form; "-owy" adjectives are recognised by their ending. */
    private static final Set<String> COLOURS = Set.of("czarny", "biały", "szary", "czerwony", "zielony", "niebieski",
            "żółty", "brązowy", "złoty", "srebrny", "granatowy", "błękitny", "bordowy", "beżowy", "kremowy",
            "fioletowy", "pomarańczowy", "różowy", "grafitowy", "turkusowy", "miętowy", "oliwkowy", "purpurowy",
            "seledynowy", "karmelowy", "miedziany", "stalowy", "perłowy", "przezroczysty", "transparentny",
            "matowy", "błyszczący", "ciemny", "jasny", "morski", "lazurowy", "malinowy", "bananowy", "piaskowy");
    private static final List<String> SHADES = List.of("jasno", "ciemno");
    private static final int MIN_OWY_LENGTH = 6;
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
        if (word.length() < MIN_LENGTH || !WORD.matcher(word).matches() || !isPolishColour(word)) {
            return Optional.empty();
        }
        boolean soft = word.endsWith("ki") || word.endsWith("gi");
        return Optional.of(new PolishAdjective(word.substring(0, word.length() - 1), soft));
    }

    private static boolean isPolishColour(String word) {
        String base = word;
        for (String shade : SHADES) {
            if (word.startsWith(shade) && word.length() > shade.length() + MIN_LENGTH) {
                base = word.substring(shade.length());
            }
        }
        return COLOURS.contains(base) || (base.endsWith("owy") && base.length() >= MIN_OWY_LENGTH);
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
