package pl.descgen.core.description;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tokens a language polish must not change: numbers with units, EANs, alphanumeric model names
 * (S24, A55), camel-case names (iPhone, MagSafe) and trademarks. A polished text is accepted only
 * if it carries exactly the same multiset of tokens.
 */
public final class ProtectedTokens {

    private static final Pattern TAGS = Pattern.compile("<[^>]*>");
    private static final Pattern SPACES = Pattern.compile("[\\s\\u00A0]+");
    /** Units that change the meaning of a number; longer spellings first so "mAh" is not read as "m". */
    private static final String UNITS = "mAh|kWh|Wh|kW|mW|W|mA|Ah|A|kV|V|GHz|MHz|kHz|Hz|km|cm|mm|µm|μm|nm|m"
            + "|kg|mg|g|ml|l|L|TB|GB|MB|kB|H|lm|dB|°C|°|%|szt\\.?|pcs|in";
    private static final List<Pattern> PATTERNS = List.of(
            // a sign belongs to the quantity unless it joins two numbers, as in the range "10-20"
            Pattern.compile("(?:(?<![\\p{L}\\d.,])[-+\u2212])?\\d+(?:[.,]\\d+)?\\s?(?:" + UNITS + ")?"
                    + "(?![\\p{L}\\d])"),
            Pattern.compile("\\b(?=[\\p{L}\\d]*\\d)(?=[\\p{L}\\d]*\\p{L})[\\p{L}\\d]+\\b"),
            Pattern.compile("\\b\\p{L}*\\p{Ll}\\p{Lu}[\\p{L}\\d]*"),
            Pattern.compile("[\\p{L}\\d]+[™®]"));

    private ProtectedTokens() {
    }

    /** Token counts in the text, HTML tags ignored. */
    public static Map<String, Integer> extract(String html) {
        String text = TAGS.matcher(html).replaceAll(" ").replace("&nbsp;", " ");
        // "500  g" after removing markup must read like "500 g"
        text = SPACES.matcher(text).replaceAll(" ");
        Map<String, Integer> counts = new TreeMap<>();
        for (Pattern pattern : PATTERNS) {
            Matcher m = pattern.matcher(text);
            while (m.find()) {
                String token = m.group().replace(" ", "").replace(',', '.').replace('\u2212', '-');
                if (!token.isEmpty()) {
                    counts.merge(token, 1, Integer::sum);
                }
            }
        }
        return counts;
    }

    /** Human-readable differences; empty when the polished text is safe to use. */
    public static List<String> differences(String original, String polished) {
        Map<String, Integer> before = extract(original);
        Map<String, Integer> after = extract(polished);
        List<String> out = new ArrayList<>();
        before.forEach((token, count) -> {
            int now = after.getOrDefault(token, 0);
            if (now < count) {
                out.add("lost '" + token + "'");
            }
        });
        after.forEach((token, count) -> {
            int was = before.getOrDefault(token, 0);
            if (count > was) {
                out.add("added '" + token + "'");
            }
        });
        return out;
    }
}
