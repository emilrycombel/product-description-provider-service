package pl.descgen.core.application;

import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.offer.OfferContent;
import pl.descgen.core.offer.OfferImage;
import pl.descgen.core.offer.OfferPromptInput;
import pl.descgen.core.offer.OfferVersion;
import pl.descgen.core.port.out.ImageFetcher;
import pl.descgen.core.port.out.OfferRepository;
import pl.descgen.core.port.out.StructuredDataRepository;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.StructuredData;

/**
 * Builds what the offer models receive. Images are attached only for models with VISION; an image that
 * cannot be loaded (blocked, not an image, gone, or its server failing) is described as unavailable instead
 * of failing the step, so the auditor reports it as not inspected. An interrupted download still fails it.
 */
final class OfferInputs {

    static final String NO_VISION = "the model has no VISION capability";

    private final OfferRepository offers;
    private final StructuredDataRepository structured;
    private final ImageFetcher fetcher;
    private final Clock clock;

    OfferInputs(OfferRepository offers, StructuredDataRepository structured, ImageFetcher fetcher, Clock clock) {
        this.offers = offers;
        this.structured = structured;
        this.fetcher = fetcher;
        this.clock = clock;
    }

    OfferPromptInput build(OfferVersion version, ResolvedModel model) {
        OfferContent content = version.content();
        boolean vision = model.model().capabilities().contains(Capability.VISION);
        List<OfferPromptInput.Image> images = new ArrayList<>();
        for (OfferImage image : content.images()) {
            images.add(vision ? load(image) : new OfferPromptInput.Image(image.position(), image.reference(), null,
                    NO_VISION));
        }
        return new OfferPromptInput(version.offerId(), content, facts(content), images,
                LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC));
    }

    private List<Fact> facts(OfferContent content) {
        ExternalId productId = content.productId();
        Integer dataVersion = content.productDataVersion();
        if (productId == null || dataVersion == null) {
            return List.of();
        }
        return structured.findVersion(productId, dataVersion).map(StructuredData::facts).orElse(List.of());
    }

    private OfferPromptInput.Image load(OfferImage image) {
        URI url = image.url();
        if (url == null) {
            // the version's media type is the one sent with it; the stored bytes may first have come with another
            return offers.findImage(String.valueOf(image.sha256()))
                    .map(blob -> available(image, new ImageBlob(blob.bytes(), String.valueOf(image.mediaType()))))
                    .orElseGet(() -> unavailable(image, "the inline image is no longer stored"));
        }
        try {
            return available(image, fetcher.fetch(url));
        } catch (InvalidInputException e) {
            return unavailable(image, Objects.requireNonNullElse(e.getMessage(), "the image could not be loaded"));
        } catch (TransientFailureException e) {
            if (Thread.currentThread().isInterrupted()) {
                throw e;
            }
            // a server that is down or slow is not retried here: the model reads the offer without this image
            return unavailable(image, "the image could not be downloaded: " + e.getMessage());
        }
    }

    private static OfferPromptInput.Image available(OfferImage image, ImageBlob pixels) {
        return new OfferPromptInput.Image(image.position(), image.reference(), pixels, null);
    }

    private static OfferPromptInput.Image unavailable(OfferImage image, String reason) {
        return new OfferPromptInput.Image(image.position(), image.reference(), null, reason);
    }
}
