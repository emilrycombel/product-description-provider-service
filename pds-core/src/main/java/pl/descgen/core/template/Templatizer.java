package pl.descgen.core.template;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.FactKeys;
import pl.descgen.core.product.StructuredData;

/**
 * Replaces variant values in a finished description with placeholders. Refuses, rather than
 * produce a template that would render wrong text, when a value cannot be located unambiguously.
 */
public final class Templatizer {

    static final int MIN_LITERAL_LENGTH = 2;
    /** Units that make a number a pieces count: "2 szt.", "3 sztuki", "2-pak". */
    private static final String COUNT_UNIT = PieceCount.UNIT;
    /** "1 x Zestaw" in package contents multiplies an item; it is not the pieces count. */
    private static final Pattern MULTIPLIER = Pattern.compile("\\s?[x×](?!\\p{L})");
    /** A token the colour check reads whole: letters and digits, joined by hyphens ("czarno-biały", "czarny2"). */
    private static final Pattern PART = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+(?:-[\\p{L}\\p{N}]+)*");

    /**
     * Templatised title and sections, or the reason it was refused.
     *
     * @param titleTemplate   title with placeholders
     * @param sections        sections with placeholders
     * @param placeholderKeys keys that were replaced at least once
     * @param refusal         why no template could be made, or null
     */
    public record Result(String titleTemplate, List<DescriptionSection> sections, Set<String> placeholderKeys,
            @org.jspecify.annotations.Nullable String refusal) {

        public Result {
            sections = List.copyOf(sections);
            placeholderKeys = Set.copyOf(placeholderKeys);
        }

        public boolean refused() {
            return refusal != null;
        }

        static Result refuse(String reason) {
            return new Result("", List.of(), Set.of(), reason);
        }
    }

    public Result templatise(String title, List<DescriptionSection> sections, StructuredData data,
            Set<String> variantKeys) {
        List<String> tooShort = new ArrayList<>();
        Variants variants = variants(data, variantKeys, tooShort);
        List<String> htmlTexts = new ArrayList<>();
        sections.forEach(s -> s.texts().forEach(t -> htmlTexts.add(t.html())));
        Optional<String> problem = tooShort.stream().findFirst()
                .or(() -> overlapping(variants))
                .or(() -> placeholderSyntax(title, htmlTexts))
                .or(() -> ambiguous(variants.literals(), data, title, htmlTexts))
                .or(() -> variants.colour() == null ? Optional.empty()
                        : unfillableForm(variants.colour(), title, htmlTexts))
                .or(() -> variants.count() == null ? Optional.empty()
                        : countWithoutUnit(variants.count(), title, htmlTexts));
        if (problem.isPresent()) {
            return Result.refuse(problem.get());
        }
        Set<String> used = new LinkedHashSet<>();
        String titleTemplate = replace(title, variants, false, used);
        List<DescriptionSection> templated = new ArrayList<>();
        for (DescriptionSection section : sections) {
            List<DescriptionItem> items = new ArrayList<>();
            for (DescriptionItem item : section.items()) {
                items.add(item instanceof DescriptionItem.Text text
                        ? new DescriptionItem.Text(replace(text.html(), variants, true, used))
                        : item);
            }
            templated.add(section.withItems(items));
        }
        return new Result(titleTemplate, templated, used, null);
    }

    /**
     * The product's variant values: a colour that is a Polish adjective and a pieces count are
     * located by form and by unit, every other value as written. Values too short to locate are
     * reported in {@code tooShort}.
     */
    private static Variants variants(StructuredData data, Set<String> variantKeys, List<String> tooShort) {
        Map<String, String> literals = new LinkedHashMap<>();
        PolishAdjective colour = null;
        String count = null;
        for (String key : new TreeSet<>(variantKeys)) {
            Optional<Fact> fact = data.fact(key);
            if (fact.isEmpty()) {
                continue;
            }
            String literal = FactKeys.isMultiValued(key)
                    ? String.join(", ", fact.get().values())
                    : fact.get().firstValue();
            Optional<PolishAdjective> adjective = FactKeys.COLOR.equals(key) ? PolishAdjective.of(literal)
                    : Optional.empty();
            // a count stored with its unit ("2 szt.") is still located by its number, in every unit spelling
            Optional<String> pieces = FactKeys.PIECES_IN_PACKAGE.equals(key) ? PieceCount.of(literal)
                    : Optional.empty();
            if (adjective.isPresent()) {
                colour = adjective.get();
            } else if (pieces.isPresent()) {
                count = pieces.get();
            } else if (literal.length() < MIN_LITERAL_LENGTH) {
                tooShort.add("value of " + key + " is too short to locate: '" + literal + "'");
            } else {
                literals.put(key, literal);
            }
        }
        return new Variants(literals, colour, count);
    }

    /** Values that contain each other cannot be told apart; the colour counts by its base form. */
    private static Optional<String> overlapping(Variants variants) {
        Map<String, String> values = new LinkedHashMap<>(variants.literals());
        if (variants.colour() != null) {
            values.put(FactKeys.COLOR, variants.colour().form("y"));
        }
        return overlapping(values);
    }

    private static Optional<String> placeholderSyntax(String title, List<String> htmlTexts) {
        List<String> texts = new ArrayList<>(htmlTexts);
        texts.add(title);
        return texts.stream().anyMatch(t -> Placeholders.ANY.matcher(t).find())
                ? Optional.of("description already contains placeholder syntax")
                : Optional.empty();
    }

    private static Optional<String> overlapping(Map<String, String> literals) {
        List<Map.Entry<String, String>> entries = new ArrayList<>(literals.entrySet());
        for (int i = 0; i < entries.size(); i++) {
            for (int j = 0; j < entries.size(); j++) {
                if (i != j && entries.get(i).getValue().contains(entries.get(j).getValue())) {
                    return Optional.of("values of " + entries.get(i).getKey() + " and " + entries.get(j).getKey()
                            + " overlap");
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Where a literal is looked for: the title as plain text, each description text by its text
     * nodes in both raw and HTML-escaped form.
     */
    private record Scope(List<String> parts, List<String> forms, @org.jspecify.annotations.Nullable String html) {
    }

    /** The raw and the HTML-escaped spelling, once each when they are the same. */
    private static List<String> forms(String value) {
        return List.copyOf(new LinkedHashSet<>(List.of(value, Placeholders.escapeHtml(value))));
    }

    private static List<Scope> scopes(String value, String title, List<String> htmlTexts) {
        List<Scope> out = new ArrayList<>();
        out.add(new Scope(List.of(title), List.of(value), null));
        List<String> forms = forms(value);
        for (String html : htmlTexts) {
            out.add(new Scope(Placeholders.textNodes(html), forms, html));
        }
        return out;
    }

    private static Optional<String> ambiguous(Map<String, String> literals, StructuredData data, String title,
            List<String> htmlTexts) {
        for (Map.Entry<String, String> entry : literals.entrySet()) {
            String what = "'" + entry.getValue() + "' (" + entry.getKey() + ")";
            for (Scope scope : scopes(entry.getValue(), title, htmlTexts)) {
                Optional<String> problem = ambiguousIn(scope, what);
                if (problem.isPresent()) {
                    return problem;
                }
            }
            if (FactKeys.isMultiValued(entry.getKey())) {
                Optional<String> stray = strayListValue(entry.getKey(), entry.getValue(), data, title, htmlTexts);
                if (stray.isPresent()) {
                    return stray;
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<String> ambiguousIn(Scope scope, String what) {
        for (String form : scope.forms()) {
            int inNodes = 0;
            for (String part : scope.parts()) {
                int bounded = Placeholders.countBounded(part, form);
                if (Placeholders.countAll(part, form) != bounded) {
                    return Optional.of(what + " also appears inside another word");
                }
                if (Placeholders.countBoundedIgnoringCase(part, form) != bounded) {
                    // "Blue" next to "blue" would stay behind unreplaced and name the wrong variant
                    return Optional.of(what + " also appears with different capitalisation");
                }
                inNodes += bounded;
            }
            String html = scope.html();
            if (html != null && Placeholders.countBounded(Placeholders.withoutTags(html), form) > inNodes) {
                return Optional.of(what + " is split by markup");
            }
        }
        return Optional.empty();
    }

    /** A list value mentioned on its own cannot be swapped for a sibling with a different list. */
    private static Optional<String> strayListValue(String key, String joined, StructuredData data, String title,
            List<String> htmlTexts) {
        List<String> values = data.values(key);
        if (values.size() < 2) {
            return Optional.empty();
        }
        Pattern fullList = Placeholders.boundedAny(forms(joined));
        for (Scope scope : scopes(joined, title, htmlTexts)) {
            for (String part : scope.parts()) {
                String without = fullList.matcher(part).replaceAll(" ");
                for (String value : values) {
                    for (String form : forms(value)) {
                        if (Placeholders.countBounded(without, form) > 0) {
                            return Optional.of("'" + value + "' (" + key + ") is mentioned outside the full list");
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * What a template replaces: literal values, the colour's forms and the pieces count.
     *
     * @param literals value per key, replaced where they occur as whole words
     * @param colour   colour whose adjective forms become form placeholders, or null
     * @param count    pieces count replaced where a unit follows it, or null
     */
    private record Variants(Map<String, String> literals, @org.jspecify.annotations.Nullable PolishAdjective colour,
            @org.jspecify.annotations.Nullable String count) {
    }

    /**
     * Refuses when the colour's stem starts a word that is not a form the template can fill for a
     * sibling ("czarno-biały", "CZARNY"), or when markup splits one of its forms.
     */
    private static Optional<String> unfillableForm(PolishAdjective colour, String title, List<String> htmlTexts) {
        List<String> parts = new ArrayList<>(List.of(title));
        for (String html : htmlTexts) {
            List<String> nodes = Placeholders.textNodes(html);
            parts.addAll(nodes);
            long inNodes = nodes.stream().mapToLong(n -> stemWords(n, colour).size()).sum();
            if (stemWords(Placeholders.withoutTags(html), colour).size() > inNodes) {
                return Optional.of("'" + colour.form("y") + "' (color) is split by markup");
            }
        }
        for (String part : parts) {
            for (String word : stemWords(part, colour)) {
                if (formPlaceholder(word, colour).isEmpty()) {
                    return Optional.of("'" + colour.form("y") + "' (color) appears as '" + word
                            + "', a form the template cannot fill for another colour");
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Tokens with a part that starts with the colour's stem. A compound ("czarno-biały") or a
     * token with digits ("czarny2") comes back whole, so it is refused rather than half replaced.
     */
    private static List<String> stemWords(String text, PolishAdjective colour) {
        List<String> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(text);
        while (m.find()) {
            Matcher part = PART.matcher(m.group());
            while (part.find()) {
                if (part.group().toLowerCase(Locale.ROOT).startsWith(colour.stem())) {
                    out.add(m.group());
                    break;
                }
            }
        }
        return out;
    }

    /** The placeholder for one written form of the colour: lower case, or with a capital first letter. */
    private static Optional<String> formPlaceholder(String word, PolishAdjective colour) {
        String lower = word.toLowerCase(Locale.ROOT);
        boolean capital = !word.equals(lower);
        if (capital && !word.equals(Character.toUpperCase(lower.charAt(0)) + lower.substring(1))) {
            return Optional.empty();
        }
        return colour.formOf(lower).map(form -> Placeholders.of(FactKeys.COLOR, form, capital));
    }

    /**
     * Refuses when the pieces count also appears as a number with no unit after it ("zestaw 2
     * szkieł"): that number would keep naming this product's count for a sibling. Decimals ("2.5D")
     * and multipliers in package contents ("1 x Zestaw") are not counts.
     */
    private static Optional<String> countWithoutUnit(String count, String title, List<String> htmlTexts) {
        List<String> parts = new ArrayList<>(List.of(title));
        htmlTexts.forEach(html -> parts.addAll(Placeholders.textNodes(html)));
        Pattern number = Pattern.compile("(?<![\\p{L}\\p{N}.,])" + count + "(?![\\p{L}\\p{N}]|[.,]\\p{N})");
        Pattern unit = Pattern.compile(COUNT_UNIT);
        for (String part : parts) {
            Matcher m = number.matcher(part);
            while (m.find()) {
                String rest = part.substring(m.end());
                if (!unit.matcher(rest).lookingAt() && !MULTIPLIER.matcher(rest).lookingAt()) {
                    return Optional.of("'" + count + "' (piecesInPackage) also appears without a unit"
                            + " such as 'szt.'");
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Replaces every variant in one pass over the original text, so a placeholder that was just
     * written is never searched again. In HTML only text nodes are touched.
     */
    private static String replace(String text, Variants variants, boolean html, Set<String> used) {
        Map<String, String> keyByForm = new LinkedHashMap<>();
        variants.literals().forEach((key, value) ->
                keyByForm.put(html ? Placeholders.escapeHtml(value) : value, key));
        List<String> alternatives = new ArrayList<>();
        if (!keyByForm.isEmpty()) {
            alternatives.add("(?<lit>" + Placeholders.boundedAny(keyByForm.keySet()).pattern() + ")");
        }
        if (variants.count() != null) {
            alternatives.add("(?<count>(?<![\\p{L}\\p{N}.,])" + variants.count() + "(?=" + COUNT_UNIT + "))");
        }
        if (variants.colour() != null) {
            alternatives.add("(?<word>(?<![\\p{L}\\p{N}])\\p{L}+(?![\\p{L}\\p{N}]))");
        }
        if (alternatives.isEmpty()) {
            return text;
        }
        Pattern any = Pattern.compile(String.join("|", alternatives));
        return html
                ? Placeholders.mapTextNodes(text, node -> replaceIn(node, any, keyByForm, variants, used))
                : replaceIn(text, any, keyByForm, variants, used);
    }

    private static String replaceIn(String text, Pattern any, Map<String, String> keyByForm, Variants variants,
            Set<String> used) {
        Matcher m = any.matcher(text);
        StringBuilder out = new StringBuilder(text.length());
        while (m.find()) {
            String replacement = m.group();
            if (keyByForm.containsKey(m.group()) && m.start("lit") >= 0) {
                String key = Objects.requireNonNull(keyByForm.get(m.group()), "matched form has a key");
                used.add(key);
                replacement = Placeholders.of(key);
            } else if (variants.count() != null && m.group().equals(variants.count())) {
                used.add(FactKeys.PIECES_IN_PACKAGE);
                replacement = Placeholders.of(FactKeys.PIECES_IN_PACKAGE);
            } else if (variants.colour() != null) {
                Optional<String> form = formPlaceholder(m.group(), variants.colour());
                if (form.isPresent()) {
                    used.add(FactKeys.COLOR);
                    replacement = form.get();
                }
            }
            m.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(out);
        return out.toString();
    }
}
