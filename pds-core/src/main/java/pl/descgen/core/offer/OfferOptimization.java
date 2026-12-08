package pl.descgen.core.offer;

import java.util.List;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.RawJson;

/**
 * The optimization model's answer: the whole JSON as returned, and the proposals the service checks.
 *
 * @param result              the answer, as returned
 * @param action              KEEP, IMPROVE_TITLE, IMPROVE_DESCRIPTION, IMPROVE_IMAGES, MULTIPLE_IMPROVEMENTS or
 *                            VERIFY_FACTS
 * @param proposedTitle       new title, or null to keep the current one
 * @param proposedDescription new description sections, or null to keep the current one
 */
public record OfferOptimization(
        RawJson result,
        String action,
        @Nullable String proposedTitle,
        @Nullable List<Section> proposedDescription) {

    public OfferOptimization {
        if (proposedDescription != null) {
            proposedDescription = List.copyOf(proposedDescription);
        }
    }

    /**
     * One section of a proposed Allegro description.
     *
     * @param items its items
     */
    public record Section(List<Item> items) {

        public Section {
            items = List.copyOf(items);
        }
    }

    /**
     * One item of a section.
     *
     * @param type    TEXT or IMAGE, as the model wrote it
     * @param content HTML of a TEXT item, URL of an IMAGE item
     */
    public record Item(String type, String content) {
    }
}
