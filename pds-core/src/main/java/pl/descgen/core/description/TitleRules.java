package pl.descgen.core.description;

import java.util.ArrayList;
import java.util.List;

/** Allegro title rules: 12 to 75 characters, at least three words, no emoji. */
public final class TitleRules {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 75;
    public static final int MIN_WORDS = 3;

    private TitleRules() {
    }

    public static int length(String title) {
        return title.codePointCount(0, title.length());
    }

    public static List<String> violations(String title) {
        List<String> out = new ArrayList<>();
        int length = length(title);
        if (length < MIN_LENGTH || length > MAX_LENGTH) {
            out.add("title has " + length + " characters; allowed " + MIN_LENGTH + " to " + MAX_LENGTH);
        }
        String stripped = title.strip();
        int words = stripped.isEmpty() ? 0 : stripped.split("\\s+").length;
        if (words < MIN_WORDS) {
            out.add("title has " + words + " words; at least " + MIN_WORDS + " required");
        }
        if (title.codePoints().anyMatch(TitleRules::isEmoji)) {
            out.add("title must not contain emoji");
        }
        return out;
    }

    static boolean isEmoji(int codePoint) {
        return (codePoint >= 0x1F000 && codePoint <= 0x1FAFF)
                || (codePoint >= 0x2600 && codePoint <= 0x27BF)
                || codePoint == 0x2B50
                || codePoint == 0xFE0F;
    }
}
