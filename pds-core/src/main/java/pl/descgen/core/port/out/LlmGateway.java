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
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferPromptInput;
import pl.descgen.core.product.ExtractedFact;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.SourceBundle;

/**
 * Every model call the core makes. Implementations own the wire format, JSON schemas and parsing.
 * They throw {@code TransientFailureException} for retryable failures, which includes an answer
 * that is not the requested JSON (a new sample usually is), and {@code InvalidInputException}
 * with code {@code MODEL_CALL_FAILED} when the server refuses the request.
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

    /**
     * Polished texts in input order. Models sometimes merge or drop texts, so the count may differ
     * from the input; callers must compare and fall back to the originals (DescriptionPolisher does).
     */
    List<String> polish(List<String> htmlTexts, String systemPrompt, String language, ResolvedModel model);

    /** Scores an offer with the audit prompt; the answer must carry the scores the service reads. */
    OfferAudit auditOffer(OfferPromptInput input, String systemPrompt, ResolvedModel model);

    /** Writes optimization hints for an audited offer. */
    OfferOptimization optimizeOffer(OfferPromptInput input, OfferAudit audit, String systemPrompt,
            ResolvedModel model);

    List<String> listRemoteModels(LlmEndpoint endpoint);

    ProbeResult probe(ResolvedModel model);
}
