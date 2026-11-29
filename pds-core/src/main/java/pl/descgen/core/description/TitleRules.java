package pl.descgen.core.description;

import java.util.ArrayList;
import java.util.List;

/** Allegro title rules: 12 to 75 characters, at least three words, no emoji. */
public final class TitleRules {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 75;
    public static final int MIN_WORDS = 3;
    private static final int VARIATION_SELECTOR_16 = 0xFE0F;
    private static final int ZERO_WIDTH_JOINER = 0x200D;
    private static final int LATIN_1_END = 0xFF;
    private static final int TRADE_MARK = 0x2122;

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
        if (codePoint == VARIATION_SELECTOR_16 || codePoint == ZERO_WIDTH_JOINER
                || Character.isEmojiPresentation(codePoint)) {
            return true;
        }
        // pictographs such as U+231A; the trade mark sign and Latin-1 (c) and (r) are ordinary title text
        return codePoint > LATIN_1_END && codePoint != TRADE_MARK && Character.isExtendedPictographic(codePoint);
    }
}
