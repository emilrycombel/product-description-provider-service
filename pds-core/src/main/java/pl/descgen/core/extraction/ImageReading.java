package pl.descgen.core.extraction;

import java.util.List;
import pl.descgen.core.product.ExtractedFact;
import pl.descgen.core.product.ImageAnalysis;

/**
 * What a vision model read from one image.
 *
 * @param analysis role and depicted features
 * @param facts    facts, each tagged PRODUCT or CONTEXT, with IMAGE provenance
 */
public record ImageReading(ImageAnalysis analysis, List<ExtractedFact> facts) {

    public ImageReading {
        facts = List.copyOf(facts);
    }
}
