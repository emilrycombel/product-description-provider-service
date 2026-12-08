package pl.descgen.core.offer;

import java.net.URI;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;

/**
 * A gallery image of an offer: a URL fetched when the offer is analysed, or inline bytes stored by
 * their SHA-256.
 *
 * @param position  gallery position, 0 for the main image
 * @param url       image URL, or null for an inline image
 * @param sha256    SHA-256 of the inline bytes, or null for a URL
 * @param mediaType media type of the inline bytes, or null for a URL
 */
public record OfferImage(int position, @Nullable URI url, @Nullable String sha256, @Nullable String mediaType) {

    public OfferImage {
        if ((url == null) == (sha256 == null)) {
            throw new InvalidInputException("an offer image needs exactly one of url or inline bytes");
        }
        if (position < 0) {
            throw new InvalidInputException("image positions start at 0");
        }
    }

    public static OfferImage ofUrl(int position, URI url) {
        return new OfferImage(position, url, null, null);
    }

    public static OfferImage inline(int position, String sha256, String mediaType) {
        return new OfferImage(position, null, sha256, mediaType);
    }

    public boolean isInline() {
        return sha256 != null;
    }

    /** What identifies the image for change detection and in model input: the URL or "sha256:…". */
    public String reference() {
        return url != null ? url.toString() : "sha256:" + sha256;
    }
}
