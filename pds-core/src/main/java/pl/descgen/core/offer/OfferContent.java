package pl.descgen.core.offer;

import java.util.List;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.Hashing;
import pl.descgen.core.common.RawJson;

/**
 * Everything an analysis reads, as ingested. Two ingestions with equal content hash are the same offer
 * state, so a resend does not start a new analysis unless forced.
 *
 * @param title              current offer title
 * @param description        current Allegro description ({@code {"sections": [...]}})
 * @param images             gallery in order
 * @param category           Allegro category id or path, as the caller knows it
 * @param parameters         offer parameters, free JSON
 * @param keywordEvidence    search-demand evidence, free JSON
 * @param performance        offer performance data, free JSON
 * @param gpsr               safety information, manufacturer and EU responsible person, free JSON
 * @param productId          product of this service whose structured data are the verified facts
 * @param productDataVersion structured data version used as facts
 */
public record OfferContent(
        String title,
        RawJson description,
        List<OfferImage> images,
        @Nullable String category,
        @Nullable RawJson parameters,
        @Nullable RawJson keywordEvidence,
        @Nullable RawJson performance,
        @Nullable RawJson gpsr,
        @Nullable ExternalId productId,
        @Nullable Integer productDataVersion) {

    public OfferContent {
        images = List.copyOf(images);
    }

    /** SHA-256 over every field; the product facts count through their version. */
    public String hash() {
        StringBuilder out = new StringBuilder(title.length() + description.length() + 256);
        Hashing.field(out, title);
        Hashing.field(out, description.json());
        for (OfferImage image : images) {
            // an inline image is its bytes and the media type it was sent with
            Hashing.field(out, image.position() + "=" + image.reference()
                    + (image.isInline() ? ";" + image.mediaType() : ""));
        }
        Hashing.field(out, category);
        Hashing.field(out, parameters == null ? null : parameters.json());
        Hashing.field(out, keywordEvidence == null ? null : keywordEvidence.json());
        Hashing.field(out, performance == null ? null : performance.json());
        Hashing.field(out, gpsr == null ? null : gpsr.json());
        Hashing.field(out, productId == null ? null : productId.value());
        Hashing.field(out, productDataVersion == null ? null : productDataVersion.toString());
        return Hashing.sha256Hex(out.toString());
    }
}
