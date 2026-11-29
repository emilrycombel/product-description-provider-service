package pl.descgen.core.port.out;

import java.util.List;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.StructuredData;

/**
 * Everything the description model gets.
 *
 * @param systemPrompt  effective prompt text
 * @param data          structured data
 * @param language      BCP 47 tag
 * @param allowedImages images the model may place, by id
 * @param repairErrors  violations of the previous attempt; empty on the first attempt
 * @param previousDraft the previous attempt, for repair turns
 */
public record DescriptionPromptInput(String systemPrompt, StructuredData data, String language,
        List<ProductImage> allowedImages, List<String> repairErrors, @Nullable DescriptionDraft previousDraft) {

    public DescriptionPromptInput {
        allowedImages = List.copyOf(allowedImages);
        repairErrors = List.copyOf(repairErrors);
    }

    public boolean isRepair() {
        return !repairErrors.isEmpty();
    }
}
