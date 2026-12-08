package pl.descgen.rest;

import com.fasterxml.jackson.annotation.JsonAlias;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.offer.OfferSubmission;
import pl.descgen.core.product.SourceImage;
import tools.jackson.databind.JsonNode;

/** Request bodies of the offer endpoints. */
final class OfferDtos {

    private OfferDtos() {
    }

    /**
     * An offer image.
     *
     * @param url       image URL
     * @param base64    inline bytes
     * @param mediaType media type of the inline bytes
     */
    @Schema(description = "One gallery image: a URL the service fetches, or inline base64 bytes.")
    record OfferImageDto(
            @Schema(description = "Image URL, e.g. the Allegro gallery URL.",
                    example = "https://a.allegroimg.com/original/11/abc.jpg") @Nullable String url,
            @Schema(description = "Inline image bytes, base64. Use instead of url.") @Nullable String base64,
            @Schema(description = "Media type of the inline bytes.", example = "image/jpeg")
            @Nullable String mediaType) {

        SourceImage toDomain() {
            try {
                return new SourceImage(url == null ? null : URI.create(url.strip()), base64, mediaType, null);
            } catch (IllegalArgumentException e) {
                throw new InvalidInputException("INVALID_INPUT", "image URL is not a valid URL: " + url, e);
            }
        }
    }

    /**
     * An offer to audit. Field names follow Allegro's offer JSON where they exist ({@code name} is accepted
     * for the title, and {@code category} may be {@code {"id": "..."}}).
     *
     * @param title           current title
     * @param description     current Allegro description
     * @param images          gallery in order
     * @param category        category id or path
     * @param parameters      offer parameters
     * @param keywordEvidence search-demand evidence
     * @param performance     performance data
     * @param gpsr            safety information
     * @param productId       product of this service whose structured data are the verified facts
     * @param models          model per stage
     * @param force           analyse again although nothing changed
     */
    @Schema(description = "An existing Allegro offer to audit and optimise.")
    record OfferRequest(
            @Schema(description = "Current offer title (Allegro's `name` is accepted too).",
                    example = "Szkło hartowane Spigen do iPhone 16 Pro") @JsonAlias("name") @Nullable String title,
            @Schema(description = "Current Allegro description: {\"sections\": [{\"items\": [...]}]}.")
            @Nullable JsonNode description,
            @Schema(description = "Gallery images in order; the first is the main image.")
            @Nullable List<OfferImageDto> images,
            @Schema(description = "Allegro category id or path; {\"id\": \"...\"} is accepted.")
            @Nullable JsonNode category,
            @Schema(description = "Offer parameters, any JSON.") @Nullable JsonNode parameters,
            @Schema(description = "Search-demand evidence (Campaign Planner, Allegro Ads), any JSON.")
            @Nullable JsonNode keywordEvidence,
            @Schema(description = "Views, clicks, orders and the period they cover, any JSON.")
            @Nullable JsonNode performance,
            @Schema(description = "Safety information, manufacturer and EU responsible person, any JSON.")
            @Nullable JsonNode gpsr,
            @Schema(description = "A product of this service: its latest structured data are sent as verified facts.",
                    example = "SKU-12345") @Nullable String productId,
            @Schema(description = "Model per stage, e.g. {\"OFFER_AUDIT\": \"gpt\"}.")
            @Nullable Map<String, String> models,
            @Schema(description = "Analyse again even if nothing changed since the latest version.")
            @Nullable Boolean force) {

        OfferSubmission toDomain(String offerId, boolean forceParameter) {
            if (title == null) {
                throw new InvalidInputException("title (or name) is required");
            }
            List<SourceImage> gallery = images == null ? List.of()
                    : images.stream().map(OfferImageDto::toDomain).toList();
            return new OfferSubmission(ExternalId.of(offerId), title, OfferJson.description(description), gallery,
                    OfferJson.category(category), OfferJson.canonical(parameters), OfferJson.canonical(keywordEvidence),
                    OfferJson.canonical(performance), OfferJson.canonical(gpsr),
                    productId == null || productId.isBlank() ? null : ExternalId.of(productId.strip()),
                    Dtos.models(models), forceParameter || Boolean.TRUE.equals(force));
        }
    }
}
