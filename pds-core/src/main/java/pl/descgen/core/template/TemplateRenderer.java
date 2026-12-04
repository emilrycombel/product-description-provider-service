package pl.descgen.core.template;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.FactKeys;
import pl.descgen.core.product.StructuredData;

/**
 * Fills a template from a sibling's facts. A colour placeholder with a form ({@code {{color:ym}}})
 * gets that form of the sibling's colour, so its grammar is right as written. Plain colour and
 * material placeholders are flagged so the polish stage can fix grammar in exactly those sections.
 */
public final class TemplateRenderer {

    static final Set<String> INFLECTED_KEYS = Set.of(FactKeys.COLOR, FactKeys.MATERIAL);
    /** Group of {@link Placeholders#ANY} holding the adjective form, null for a plain placeholder. */
    private static final int FORM = 3;
    private static final Pattern UNIT = Pattern.compile(PieceCount.UNIT);

    /**
     * A rendered template, or why it could not be rendered.
     *
     * @param title             filled title
     * @param sections          filled sections
     * @param needsPolish       section keys containing inflected values
     * @param missingKey        placeholder key the product has no value for, or whose value cannot fill
     *                          a form the template needs; null when complete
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
        Optional<String> unfillable = unfillableForm(template, data);
        if (unfillable.isPresent()) {
            return new Rendered("", List.of(), Set.of(), unfillable.get());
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

    /**
     * A key the product's value cannot fill: "khaki" has no form "czarnym", and a pieces value that
     * is no count ("zestaw") cannot stand before the template's unit.
     */
    private static Optional<String> unfillableForm(CollectionTemplate template, StructuredData data) {
        boolean noCount = data.fact(FactKeys.PIECES_IN_PACKAGE).map(Fact::firstValue).flatMap(PieceCount::of)
                .isEmpty();
        List<String> texts = new ArrayList<>(List.of(template.titleTemplate()));
        template.sections().forEach(s -> s.texts().forEach(t -> texts.add(t.html())));
        for (String text : texts) {
            Matcher m = Placeholders.ANY.matcher(text);
            while (m.find()) {
                if (m.group(FORM) != null && data.fact(m.group(1)).map(Fact::firstValue)
                        .flatMap(PolishAdjective::of).isEmpty()) {
                    return Optional.of(m.group(1));
                }
                if (noCount && unitFollows(text, m)) {
                    return Optional.of(m.group(1));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Whether a pieces placeholder stands before a unit ("{{piecesInPackage}} szt."). Templates
     * made before counts were located by unit cover "2 szt." whole and get the value as stored.
     */
    private static boolean unitFollows(String text, Matcher placeholder) {
        return FactKeys.PIECES_IN_PACKAGE.equals(placeholder.group(1))
                && UNIT.matcher(text).region(placeholder.end(), text.length()).lookingAt();
    }

    /** Whether the text has a plain colour or material placeholder, whose grammar polish may fix. */
    private static boolean containsInflected(String text) {
        Matcher m = Placeholders.ANY.matcher(text);
        while (m.find()) {
            if (m.group(FORM) == null && INFLECTED_KEYS.contains(m.group(1))) {
                return true;
            }
        }
        return false;
    }

    private static String fill(String text, StructuredData data, boolean html) {
        Matcher m = Placeholders.ANY.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String key = m.group(1);
            Optional<Fact> fact = data.fact(key);
            String form = m.group(FORM);
            String value = fact.map(f -> FactKeys.isMultiValued(key) ? String.join(", ", f.values()) : f.firstValue())
                    .orElse(m.group());
            if (unitFollows(text, m)) {
                // the template keeps the unit after the placeholder: "3 szt." fills in as "3"
                value = PieceCount.of(value).orElse(value);
            } else if (form != null && fact.isPresent()) {
                Optional<PolishAdjective> adjective = PolishAdjective.of(value);
                String word = adjective.isPresent() ? adjective.get().form(form) : value;
                value = "^".equals(m.group(2)) ? Character.toUpperCase(word.charAt(0)) + word.substring(1) : word;
            }
            m.appendReplacement(out, Matcher.quoteReplacement(html ? Placeholders.escapeHtml(value) : value));
        }
        m.appendTail(out);
        return out.toString();
    }
}
