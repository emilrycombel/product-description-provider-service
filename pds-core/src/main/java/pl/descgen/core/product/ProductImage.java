package pl.descgen.core.product;

import java.net.URI;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A deduplicated product image.
 *
 * @param id             stable id within the product, e.g. {@code img-3}
 * @param sha256         content hash of the kept copy
 * @param perceptualHash 64-bit perceptual hash
 * @param width          pixels
 * @param height         pixels
 * @param sourceUrls     every URL this image was found at (empty for inline images)
 * @param mediaType      media type of the kept copy
 * @param analysis       vision result, null if not analysed
 */
public record ProductImage(String id, String sha256, long perceptualHash, int width, int height,
        List<URI> sourceUrls, String mediaType, @Nullable ImageAnalysis analysis) {

    public ProductImage {
        sourceUrls = List.copyOf(sourceUrls);
    }

    public boolean allowedInDescription() {
        return analysis == null || analysis.role().usableInDescription();
    }

    public ProductImage withAnalysis(ImageAnalysis newAnalysis) {
        return new ProductImage(id, sha256, perceptualHash, width, height, sourceUrls, mediaType, newAnalysis);
    }
}
