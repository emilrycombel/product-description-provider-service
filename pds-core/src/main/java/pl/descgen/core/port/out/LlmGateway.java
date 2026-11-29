package pl.descgen.core.port.out;

import java.util.List;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryChoice;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.extraction.ImageReading;
import pl.descgen.core.extraction.ProductIdentity;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.ProbeResult;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.product.ExtractedFact;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.SourceBundle;

/**
 * Every model call the core makes. Implementations own the wire format, JSON schemas and parsing;
 * they throw {@code TransientFailureException} for retryable failures and
 * {@code InvalidInputException} with code {@code MODEL_OUTPUT_INVALID} for unusable output.
 */
public interface LlmGateway {

    ProductIdentity identifyProduct(List<String> titles, String systemPrompt, ResolvedModel model);

    List<ExtractedFact> extractTextFacts(SourceBundle source, ProductIdentity identity, String systemPrompt,
            ResolvedModel model);

    ImageReading analyseImage(String imageId, ImageBlob image, String supplierId, ProductIdentity identity,
            List<String> attributesOfInterest, String systemPrompt, ResolvedModel model);

    CategoryChoice chooseCategory(ProductIdentity identity, List<Fact> facts, List<Category> candidates,
            String systemPrompt, ResolvedModel model);

    DescriptionDraft generateDescription(DescriptionPromptInput input, ResolvedModel model);

    /** Returns one polished text per input text, same order. */
    List<String> polish(List<String> htmlTexts, String systemPrompt, String language, ResolvedModel model);

    List<String> listRemoteModels(LlmEndpoint endpoint);

    ProbeResult probe(ResolvedModel model);
}
