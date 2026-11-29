package pl.descgen.core.description;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Allegro's description HTML whitelist: {@code h1 h2 p ul ol li b}, lower case, no attributes,
 * {@code h1 h2 p ul ol} at top level only, {@code li} only in lists, {@code b} only in {@code p} and
 * {@code li}, all text inside a tag, entities well formed.
 */
public final class HtmlPolicy {

    static final Set<String> ALLOWED = Set.of("h1", "h2", "p", "ul", "ol", "li", "b");
    private static final Set<String> TOP_LEVEL = Set.of("h1", "h2", "p", "ul", "ol");
    private static final Set<String> LISTS = Set.of("ul", "ol");
    private static final Set<String> BOLD_PARENTS = Set.of("p", "li");
    private static final Pattern ENTITY = Pattern.compile("&(#\\d{1,7}|#x[0-9a-fA-F]{1,6}|[a-zA-Z][a-zA-Z0-9]{1,31});");
    private static final Pattern TAG_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9]*");
    private static final int MAX_VIOLATIONS = 20;

    /** Returns rule violations; empty means the HTML is acceptable. */
    public List<String> violations(String html) {
        Set<String> out = new LinkedHashSet<>();
        Deque<String> open = new ArrayDeque<>();
        int i = 0;
        boolean inStrayText = false;
        while (i < html.length() && out.size() < MAX_VIOLATIONS) {
            char c = html.charAt(i);
            if (c == '<') {
                inStrayText = false;
                int end = html.indexOf('>', i);
                if (end < 0) {
                    out.add("unterminated tag at position " + i);
                    break;
                }
                tag(html.substring(i + 1, end), open, out);
                i = end + 1;
                continue;
            }
            if (c == '&' && !ENTITY.matcher(html).region(i, html.length()).lookingAt()) {
                out.add("unescaped '&' at position " + i + " (use &amp;)");
            } else if (c == '>') {
                out.add("unescaped '>' at position " + i + " (use &gt;)");
            }
            if (!Character.isWhitespace(c) && !inStrayText) {
                inStrayText = reportStrayText(open.peek(), i, out);
            }
            i++;
        }
        for (String unclosed : open) {
            out.add("unclosed <" + unclosed + ">");
        }
        return List.copyOf(out).subList(0, Math.min(out.size(), MAX_VIOLATIONS));
    }

    /** Reports text that is not inside a block element; returns whether it was reported. */
    private static boolean reportStrayText(@Nullable String parent, int position, Set<String> out) {
        if (parent == null) {
            out.add("text outside of any tag at position " + position);
            return true;
        }
        if (LISTS.contains(parent)) {
            out.add("text directly inside <" + parent + "> at position " + position);
            return true;
        }
        return false;
    }

    private static void tag(String raw, Deque<String> open, Set<String> out) {
        boolean closing = raw.startsWith("/");
        String body = closing ? raw.substring(1) : raw;
        Matcher m = TAG_NAME.matcher(body);
        if (!m.lookingAt()) {
            out.add("malformed tag <" + raw + ">");
            return;
        }
        String name = m.group();
        String lower = name.toLowerCase(Locale.ROOT);
        if (!name.equals(lower)) {
            out.add("tag <" + name + "> must be lower case");
        }
        if (!ALLOWED.contains(lower)) {
            out.add("tag <" + lower + "> is not allowed");
        }
        if (!body.substring(m.end()).isBlank()) {
            out.add("attributes are not allowed on <" + lower + ">");
        }
        if (closing) {
            close(lower, open, out);
        } else {
            checkParent(lower, open.peek(), out);
            open.push(lower);
        }
    }

    private static void close(String name, Deque<String> open, Set<String> out) {
        if (name.equals(open.peek())) {
            open.pop();
        } else {
            out.add("unexpected </" + name + ">" + (open.isEmpty() ? "" : " while <" + open.peek() + "> is open"));
            if (open.contains(name)) {
                while (!name.equals(open.pop())) {
                    // unwind to the matching tag so later checks stay meaningful
                }
            }
        }
    }

    private static void checkParent(String name, @Nullable String parent, Set<String> out) {
        if (TOP_LEVEL.contains(name) && parent != null) {
            out.add("<" + name + "> must not be nested inside <" + parent + ">");
        } else if ("li".equals(name) && (parent == null || !LISTS.contains(parent))) {
            out.add("<li> must be inside <ul> or <ol>");
        } else if ("b".equals(name) && (parent == null || !BOLD_PARENTS.contains(parent))) {
            out.add("<b> is only allowed inside <p> or <li>" + (parent == null ? "" : ", found in <" + parent + ">"));
        }
    }
}
