package pl.descgen.core.product;

import java.util.List;

/**
 * Vision result for an image, kept for section image suggestions.
 *
 * @param role    classification
 * @param depicts short phrases of what is visible, e.g. "applicator frame"
 */
public record ImageAnalysis(ImageRole role, List<String> depicts) {

    public ImageAnalysis {
        depicts = List.copyOf(depicts);
    }
}
