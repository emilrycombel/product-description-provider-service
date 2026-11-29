package pl.descgen.core.template;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.FactKeys;
import pl.descgen.core.product.StructuredData;

/**
 * Fills a template from a sibling's facts. Values Polish inflects (colour, material) are flagged
 * so the polish stage can fix grammar in exactly those sections.
 */
public final class TemplateRenderer {

    static final Set<String> INFLECTED_KEYS = Set.of(FactKeys.COLOR, FactKeys.MATERIAL);

    /**
     * A rendered template, or why it could not be rendered.
     *
     * @param title             filled title
     * @param sections          filled sections
     * @param needsPolish       section keys containing inflected values
     * @param missingKey        placeholder key the product has no value for, or null
     */
    public record Rendered(String title, List<DescriptionSection> sections, Set<String> needsPolish,
            @Nullable String missingKey) {

        public Rendered {
            sections = List.copyOf(sections);
            needsPolish = Set.copyOf(needsPolish);
        }

        public boolean complete() {
            return missingKey == null;
        }
    }

    public Rendered render(CollectionTemplate template, StructuredData data) {
        for (String key : template.placeholderKeys()) {
            if (data.fact(key).isEmpty()) {
                return new Rendered("", List.of(), Set.of(), key);
            }
        }
        String title = fill(template.titleTemplate(), data, false);
        List<DescriptionSection> sections = new ArrayList<>();
        Set<String> needsPolish = new LinkedHashSet<>();
        for (DescriptionSection section : template.sections()) {
            List<DescriptionItem> items = new ArrayList<>();
            for (DescriptionItem item : section.items()) {
                if (item instanceof DescriptionItem.Text text) {
                    if (containsInflected(text.html())) {
                        needsPolish.add(section.sectionKey());
                    }
                    items.add(new DescriptionItem.Text(fill(text.html(), data, true)));
                } else {
                    items.add(item);
                }
            }
            sections.add(section.withItems(items));
        }
        return new Rendered(title, sections, needsPolish, null);
    }

    private static boolean containsInflected(String text) {
        return INFLECTED_KEYS.stream().anyMatch(k -> text.contains(Placeholders.of(k)));
    }

    private static String fill(String text, StructuredData data, boolean html) {
        Matcher m = Placeholders.ANY.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String key = m.group(1);
            Optional<Fact> fact = data.fact(key);
            String value = fact.map(f -> FactKeys.isMultiValued(key) ? String.join(", ", f.values()) : f.firstValue())
                    .orElse(m.group());
            m.appendReplacement(out, Matcher.quoteReplacement(html ? Placeholders.escapeHtml(value) : value));
        }
        m.appendTail(out);
        return out.toString();
    }
}
