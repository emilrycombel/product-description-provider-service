package pl.descgen.core.template;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Placeholder syntax and the word-boundary matching shared by templatising and rendering. */
final class Placeholders {

    /**
     * {@code {{key}}} for the value as stored, or {@code {{key:form}}} for a form of a Polish
     * adjective ({@link PolishAdjective}), with {@code ^} before the form for a capital first letter.
     */
    static final Pattern ANY = Pattern.compile("\\{\\{([A-Za-z0-9_.-]+)(?::(\\^?)(\\p{Ll}+))?}}");
    private static final Pattern TAG = Pattern.compile("<[^>]*>");

    private Placeholders() {
    }

    static String of(String key) {
        return "{{" + key + "}}";
    }

    /** A placeholder for one form of an adjective value. */
    static String of(String key, String form, boolean capital) {
        return "{{" + key + ":" + (capital ? "^" : "") + form + "}}";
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

    /** One pattern for several literals, longest first, each bounded like {@link #bounded}. */
    static Pattern boundedAny(Collection<String> literals) {
        String alternatives = literals.stream()
                .sorted(Comparator.comparingInt(String::length).reversed())
                .map(Pattern::quote)
                .collect(Collectors.joining("|"));
        return Pattern.compile("(?<![\\p{L}\\p{N}])(?:" + alternatives + ")(?![\\p{L}\\p{N}])");
    }

    static int countBoundedIgnoringCase(String text, String literal) {
        return (int) Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(literal) + "(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text).results().count();
    }

    /** The text between tags; tag names and attributes are never searched or replaced. */
    static List<String> textNodes(String html) {
        List<String> out = new ArrayList<>();
        mapTextNodes(html, node -> {
            out.add(node);
            return node;
        });
        return out;
    }

    /** Applies {@code op} to every text node and keeps the tags as they are. */
    static String mapTextNodes(String html, UnaryOperator<String> op) {
        Matcher tag = TAG.matcher(html);
        StringBuilder out = new StringBuilder(html.length());
        int last = 0;
        while (tag.find()) {
            out.append(op.apply(html.substring(last, tag.start()))).append(tag.group());
            last = tag.end();
        }
        return out.append(op.apply(html.substring(last))).toString();
    }

    /** The visible text with tags removed, to find values split by inline markup. */
    static String withoutTags(String html) {
        return TAG.matcher(html).replaceAll("");
    }

    static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
