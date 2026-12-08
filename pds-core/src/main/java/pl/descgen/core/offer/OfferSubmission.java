package pl.descgen.core.offer;

import java.util.List;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.RawJson;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.product.SourceImage;

/**
 * An offer sent for analysis.
 *
 * @param offerId         Allegro offer id
 * @param title           current title
 * @param description     current Allegro description
 * @param images          gallery in order: URLs or inline base64
 * @param category        Allegro category id or path
 * @param parameters      offer parameters
 * @param keywordEvidence search-demand evidence
 * @param performance     performance data
 * @param gpsr            safety information
 * @param productId       product whose structured data are the verified facts
 * @param models          model overrides per stage
 * @param force           analyse again even if nothing changed
 */
public record OfferSubmission(
        ExternalId offerId,
        String title,
        RawJson description,
        List<SourceImage> images,
        @Nullable String category,
        @Nullable RawJson parameters,
        @Nullable RawJson keywordEvidence,
        @Nullable RawJson performance,
        @Nullable RawJson gpsr,
        @Nullable ExternalId productId,
        ModelSelection models,
        boolean force) {

    public OfferSubmission {
        images = List.copyOf(images);
    }
}
