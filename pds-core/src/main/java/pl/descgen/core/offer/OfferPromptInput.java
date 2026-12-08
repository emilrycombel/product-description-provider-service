package pl.descgen.core.offer;

import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.product.Fact;

/**
 * What the audit and optimization models receive.
 *
 * @param offerId      offer
 * @param content      ingested content
 * @param productFacts verified facts of the linked product; empty without one
 * @param images       one entry per gallery image, in order
 * @param date         analysis date
 */
public record OfferPromptInput(ExternalId offerId, OfferContent content, List<Fact> productFacts,
        List<Image> images, LocalDate date) {

    public OfferPromptInput {
        productFacts = List.copyOf(productFacts);
        images = List.copyOf(images);
    }

    /**
     * A gallery image as offered to the model.
     *
     * @param position          gallery position
     * @param reference         URL, or "sha256:…" for inline bytes
     * @param pixels            the image, when the model can see it and it could be loaded
     * @param unavailableReason why the pixels are not attached, otherwise null
     */
    public record Image(int position, String reference, @Nullable ImageBlob pixels,
            @Nullable String unavailableReason) {
    }
}
