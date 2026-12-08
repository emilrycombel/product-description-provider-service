package pl.descgen.rest;

import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.product.SourceImage;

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
