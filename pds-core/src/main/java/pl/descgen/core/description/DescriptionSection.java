package pl.descgen.core.description;

import java.util.List;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;

/**
 * One section of the description. {@link #items()} maps 1:1 onto Allegro's {@code items}; the other
 * fields are metadata the service keeps beside it.
 *
 * @param sectionKey  stable key, e.g. {@code feature.hardness}; image selections and templates use it
 * @param kind        role in the layout
 * @param featureKey  fact key the section is about, for FEATURE sections
 * @param items       one or two items
 * @param sourceFacts fact keys the section draws on
 */
public record DescriptionSection(String sectionKey, SectionKind kind, @Nullable String featureKey,
        List<DescriptionItem> items, List<String> sourceFacts) {

    private static final Pattern KEY = Pattern.compile("[a-z0-9][a-zA-Z0-9._-]{0,79}");

    public DescriptionSection {
        if (!KEY.matcher(sectionKey).matches()) {
            throw new InvalidInputException("section key must match [a-z0-9][a-zA-Z0-9._-]{0,79}: " + sectionKey);
        }
        items = List.copyOf(items);
        sourceFacts = List.copyOf(sourceFacts);
    }

    public DescriptionSection withItems(List<DescriptionItem> newItems) {
        return new DescriptionSection(sectionKey, kind, featureKey, newItems, sourceFacts);
    }

    public List<DescriptionItem.Text> texts() {
        return items.stream()
                .filter(DescriptionItem.Text.class::isInstance)
                .map(DescriptionItem.Text.class::cast)
                .toList();
    }
}
