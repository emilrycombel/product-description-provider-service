package pl.descgen.core.template;

import java.util.regex.Pattern;

/** Placeholder syntax and the word-boundary matching shared by templatising and rendering. */
final class Placeholders {

    static final Pattern ANY = Pattern.compile("\\{\\{([A-Za-z0-9_.-]+)}}");

    private Placeholders() {
    }

    static String of(String key) {
        return "{{" + key + "}}";
    }

    /** Matches the literal only where it is not part of a longer word or number. */
    static Pattern bounded(String literal) {
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(literal) + "(?![\\p{L}\\p{N}])");
    }

    static int countAll(String text, String literal) {
        int count = 0;
        int from = text.indexOf(literal);
        while (from >= 0) {
            count++;
            from = text.indexOf(literal, from + literal.length());
        }
        return count;
    }

    static int countBounded(String text, String literal) {
        return (int) bounded(literal).matcher(text).results().count();
    }

    static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
