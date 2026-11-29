package pl.descgen.core.product;

import java.net.URI;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;

/**
 * An image as sent by a supplier: a URL to fetch, or inline base64 bytes.
 *
 * @param url        image URL
 * @param base64     inline bytes
 * @param mediaType  media type of inline bytes
 * @param galleryUrl Allegro gallery URL, if the caller already has one
 */
public record SourceImage(@Nullable URI url, @Nullable String base64, @Nullable String mediaType,
        @Nullable String galleryUrl) {

    public SourceImage {
        if ((url == null) == (base64 == null)) {
            throw new InvalidInputException("an image needs exactly one of url or base64");
        }
        if (base64 != null && (mediaType == null || !mediaType.startsWith("image/"))) {
            throw new InvalidInputException("inline images need an image/* mediaType");
        }
    }

    public static SourceImage ofUrl(URI url) {
        return new SourceImage(url, null, null, null);
    }
}
