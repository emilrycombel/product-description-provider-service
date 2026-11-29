package pl.descgen.core.template;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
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
        Map<String, String> literals = new LinkedHashMap<>();
        for (String key : new TreeSet<>(variantKeys)) {
            Optional<Fact> fact = data.fact(key);
            if (fact.isEmpty()) {
                continue;
            }
            String literal = FactKeys.isMultiValued(key)
                    ? String.join(", ", fact.get().values())
                    : fact.get().firstValue();
            if (literal.length() < MIN_LITERAL_LENGTH) {
                return Result.refuse("value of " + key + " is too short to locate: '" + literal + "'");
            }
            literals.put(key, literal);
        }
        Optional<String> clash = overlapping(literals);
        if (clash.isPresent()) {
            return Result.refuse(clash.get());
        }
        List<String> texts = new ArrayList<>();
        texts.add(title);
        sections.forEach(s -> s.texts().forEach(t -> texts.add(t.html())));
        for (String text : texts) {
            if (Placeholders.ANY.matcher(text).find()) {
                return Result.refuse("description already contains placeholder syntax");
            }
        }
        Optional<String> ambiguity = ambiguous(literals, data, texts);
        if (ambiguity.isPresent()) {
            return Result.refuse(ambiguity.get());
        }
        Set<String> used = new LinkedHashSet<>();
        String titleTemplate = replace(title, literals, false, used);
        List<DescriptionSection> templated = new ArrayList<>();
        for (DescriptionSection section : sections) {
            List<DescriptionItem> items = new ArrayList<>();
            for (DescriptionItem item : section.items()) {
                items.add(item instanceof DescriptionItem.Text text
                        ? new DescriptionItem.Text(replace(text.html(), literals, true, used))
                        : item);
            }
            templated.add(section.withItems(items));
        }
        return new Result(titleTemplate, templated, used, null);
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

    private static Optional<String> ambiguous(Map<String, String> literals, StructuredData data, List<String> texts) {
        for (Map.Entry<String, String> entry : literals.entrySet()) {
            for (String text : texts) {
                for (String form : List.of(entry.getValue(), Placeholders.escapeHtml(entry.getValue()))) {
                    if (Placeholders.countAll(text, form) != Placeholders.countBounded(text, form)) {
                        return Optional.of("'" + entry.getValue() + "' (" + entry.getKey()
                                + ") also appears inside another word");
                    }
                }
            }
            if (FactKeys.isMultiValued(entry.getKey())) {
                Optional<String> stray = strayListValue(entry.getKey(), entry.getValue(), data, texts);
                if (stray.isPresent()) {
                    return stray;
                }
            }
        }
        return Optional.empty();
    }

    /** A list value mentioned on its own cannot be swapped for a sibling with a different list. */
    private static Optional<String> strayListValue(String key, String joined, StructuredData data,
            List<String> texts) {
        List<String> values = data.values(key);
        if (values.size() < 2) {
            return Optional.empty();
        }
        for (String text : texts) {
            String without = Placeholders.bounded(joined).matcher(text).replaceAll(" ");
            for (String value : values) {
                if (Placeholders.countBounded(without, value) > 0) {
                    return Optional.of("'" + value + "' (" + key + ") is mentioned outside the full list");
                }
            }
        }
        return Optional.empty();
    }

    private static String replace(String text, Map<String, String> literals, boolean html, Set<String> used) {
        List<Map.Entry<String, String>> ordered = new ArrayList<>(literals.entrySet());
        ordered.sort(Comparator.comparingInt((Map.Entry<String, String> e) -> e.getValue().length()).reversed());
        String out = text;
        for (Map.Entry<String, String> entry : ordered) {
            String literal = html ? Placeholders.escapeHtml(entry.getValue()) : entry.getValue();
            Matcher m = Placeholders.bounded(literal).matcher(out);
            if (m.find()) {
                used.add(entry.getKey());
                out = m.replaceAll(Matcher.quoteReplacement(Placeholders.of(entry.getKey())));
            }
        }
        return out;
    }
}
