package pl.descgen.core.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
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
 * cannot be loaded (blocked, not an image, gone) is described as unavailable instead of failing the step,
 * so the auditor reports it as not inspected. Network trouble still fails the step, to be retried.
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
        try {
            ImageBlob pixels = image.url() != null
                    ? fetcher.fetch(image.url())
                    : offers.findImage(String.valueOf(image.sha256()))
                            .orElseThrow(() -> new InvalidInputException("the inline image is no longer stored"));
            return new OfferPromptInput.Image(image.position(), image.reference(), pixels, null);
        } catch (InvalidInputException e) {
            return new OfferPromptInput.Image(image.position(), image.reference(), null,
                    java.util.Objects.requireNonNullElse(e.getMessage(), "the image could not be loaded"));
        }
    }
}
