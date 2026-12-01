package pl.descgen.core.category;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ranks leaf categories for a product by the words its path shares with the Polish category
 * keywords, so the model chooses from a short list that holds the right category.
 *
 * <p>Allegro names are short and generic ("Etui i pokrowce", "Kable"), so a category scores by:
 * <ul>
 *   <li>the share of keyword occurrences found anywhere in its path; a noun the keywords repeat
 *       counts more, and context words ("telefon") pick the branch;</li>
 *   <li>half the share of its own name's words that the keywords mention;</li>
 *   <li>a fifth of the share of other words (title, English product type) found in its path.</li>
 * </ul>
 * Words match across Polish inflection (see {@link #sameWord}). Ties go to the shorter path.
 * Matching runs in Java rather than the database, whose {@code lower()} may leave "Ł" uppercase
 * under the C locale.
 */
public final class CategoryRanker {

    static final double NAME_WEIGHT = 0.5;
    static final double CONTEXT_WEIGHT = 0.2;
    private static final int MIN_WORD = 3;
    private static final int MIN_PREFIX = 4;
    private static final int PREFIX_SLACK = 2;
    private static final Pattern WORD = Pattern.compile("\\p{L}+");
    private static final String VOWELS = "aeiouyąęó";
    private static final Set<String> STOP_WORDS = Set.of("dla", "do", "na", "od", "po", "przy", "bez", "pod",
            "nad", "oraz", "ze", "the", "for", "and", "with");

    private CategoryRanker() {
    }

    /**
     * Best categories first, at most {@code limit}; categories sharing no word are left out.
     *
     * @param keywords Polish keyword phrases; repeated words weigh more
     * @param context  other text about the product (title, type in another language); weighs less
     */
    public static List<Category> rank(String keywords, String context, List<Category> leaves, int limit) {
        List<String> occurrences = words(keywords);
        Map<String, Integer> weights = new HashMap<>();
        occurrences.forEach(w -> weights.merge(w, 1, Integer::sum));
        Set<String> contextWords = new LinkedHashSet<>(words(context));
        contextWords.removeAll(weights.keySet());
        List<Scored> scored = new ArrayList<>();
        for (Category category : leaves) {
            double score = score(category, weights, occurrences.size(), contextWords);
            if (score > 0) {
                scored.add(new Scored(category, score));
            }
        }
        return scored.stream()
                .sorted(Comparator.comparingDouble(Scored::score).reversed()
                        .thenComparingInt(s -> s.category().path().length())
                        .thenComparing(s -> s.category().path()))
                .limit(limit)
                .map(Scored::category)
                .toList();
    }

    private static double score(Category category, Map<String, Integer> weights, int total,
            Set<String> contextWords) {
        Set<String> pathWords = new LinkedHashSet<>(words(category.path()));
        Set<String> nameWords = new LinkedHashSet<>(words(category.name()));
        double score = 0;
        if (total > 0) {
            int found = 0;
            for (Map.Entry<String, Integer> word : weights.entrySet()) {
                if (containsMatch(pathWords, word.getKey())) {
                    found += word.getValue();
                }
            }
            score += (double) found / total;
        }
        if (!nameWords.isEmpty()) {
            long named = nameWords.stream().filter(w -> containsMatch(weights.keySet(), w)).count();
            score += NAME_WEIGHT * named / nameWords.size();
        }
        if (!contextWords.isEmpty()) {
            long found = contextWords.stream().filter(w -> containsMatch(pathWords, w)).count();
            score += CONTEXT_WEIGHT * found / contextWords.size();
        }
        return score;
    }

    private static boolean containsMatch(Set<String> words, String word) {
        for (String candidate : words) {
            if (sameWord(word, candidate)) {
                return true;
            }
        }
        return false;
    }

    /** Lower-cased words of three or more letters, stop words removed, in order, with repeats. */
    static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find()) {
            String word = m.group();
            if (word.length() >= MIN_WORD && !STOP_WORDS.contains(word)) {
                out.add(word);
            }
        }
        return out;
    }

    /**
     * Whether two lower-cased words are forms of one word: equal; or sharing a prefix of at least
     * four letters that leaves at most two letters of the shorter word (telefon / telefonów); or
     * with the same first letter and consonants, one consonant apart at most, which covers stems
     * whose vowel moves (kabel / kable, szkło / szkła) but not kabel / kabury.
     */
    static boolean sameWord(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        int shorter = Math.min(a.length(), b.length());
        int prefix = 0;
        while (prefix < shorter && a.charAt(prefix) == b.charAt(prefix)) {
            prefix++;
        }
        if (prefix >= MIN_PREFIX && prefix >= shorter - PREFIX_SLACK) {
            return true;
        }
        if (prefix == 0) {
            return false;
        }
        String sa = consonants(a);
        String sb = consonants(b);
        String shortSkeleton = sa.length() <= sb.length() ? sa : sb;
        String longSkeleton = sa.length() <= sb.length() ? sb : sa;
        return shortSkeleton.length() >= MIN_WORD && longSkeleton.startsWith(shortSkeleton)
                && longSkeleton.length() - shortSkeleton.length() <= 1;
    }

    private static String consonants(String word) {
        StringBuilder out = new StringBuilder(word.length());
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (VOWELS.indexOf(c) < 0) {
                out.append(c);
            }
        }
        return out.toString();
    }

    private record Scored(Category category, double score) {
    }
}
