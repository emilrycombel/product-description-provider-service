package pl.descgen.core.template;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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
        List<String> htmlTexts = new ArrayList<>();
        sections.forEach(s -> s.texts().forEach(t -> htmlTexts.add(t.html())));
        List<String> texts = new ArrayList<>(htmlTexts);
        texts.add(title);
        for (String text : texts) {
            if (Placeholders.ANY.matcher(text).find()) {
                return Result.refuse("description already contains placeholder syntax");
            }
        }
        Optional<String> ambiguity = ambiguous(literals, data, title, htmlTexts);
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
     * Replaces every literal in one pass over the original text, so a placeholder that was just
     * written is never searched again. In HTML only text nodes are touched.
     */
    private static String replace(String text, Map<String, String> literals, boolean html, Set<String> used) {
        Map<String, String> keyByForm = new LinkedHashMap<>();
        literals.forEach((key, value) -> keyByForm.put(html ? Placeholders.escapeHtml(value) : value, key));
        if (keyByForm.isEmpty()) {
            return text;
        }
        Pattern any = Placeholders.boundedAny(keyByForm.keySet());
        return html
                ? Placeholders.mapTextNodes(text, node -> replaceIn(node, any, keyByForm, used))
                : replaceIn(text, any, keyByForm, used);
    }

    private static String replaceIn(String text, Pattern any, Map<String, String> keyByForm, Set<String> used) {
        Matcher m = any.matcher(text);
        StringBuilder out = new StringBuilder(text.length());
        while (m.find()) {
            String key = Objects.requireNonNull(keyByForm.get(m.group()), "matched form has a key");
            used.add(key);
            m.appendReplacement(out, Matcher.quoteReplacement(Placeholders.of(key)));
        }
        m.appendTail(out);
        return out.toString();
    }
}
