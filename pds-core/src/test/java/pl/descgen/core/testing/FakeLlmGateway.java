package pl.descgen.core.testing;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryChoice;
import pl.descgen.core.common.RawJson;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.extraction.ImageReading;
import pl.descgen.core.extraction.ProductIdentity;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.ProbeResult;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferPromptInput;
import pl.descgen.core.port.out.DescriptionPromptInput;
import pl.descgen.core.port.out.LlmGateway;
import pl.descgen.core.product.ExtractedFact;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.ImageAnalysis;
import pl.descgen.core.product.ImageRole;
import pl.descgen.core.product.SourceBundle;

/** Scriptable model: answers are set by the test, calls are recorded. */
public class FakeLlmGateway implements LlmGateway {

    public ProductIdentity identity = new ProductIdentity("tempered glass screen protector", "Spigen", "AluminaCore");
    public final Map<String, List<ExtractedFact>> textFacts = new HashMap<>();
    public final Map<String, ImageReading> imageReadings = new HashMap<>();
    public CategoryChoice categoryChoice = new CategoryChoice(null, 0.0, "no choice scripted");
    public final Deque<DescriptionDraft> drafts = new ArrayDeque<>();
    public UnaryOperator<String> polishFunction = UnaryOperator.identity();
    public List<String> remoteModels = List.of("model-a", "model-b");
    public final List<DescriptionPromptInput> descriptionInputs = new ArrayList<>();
    public final List<List<Category>> candidateLists = new ArrayList<>();
    public final List<String> calls = new ArrayList<>();
    public RuntimeException failNextDescription;
    public RuntimeException failNextOfferCall;
    public final List<OfferPromptInput> offerInputs = new ArrayList<>();
    public OfferAudit offerAudit = new OfferAudit(new RawJson("{\"quality_score\":74}"), 74, 80, 70, null, "MINOR",
            "IMPROVE_DESCRIPTION", "TEXT_ONLY");
    public OfferOptimization offerOptimization = new OfferOptimization(
            new RawJson("{\"action\":\"IMPROVE_TITLE\"}"), "IMPROVE_TITLE",
            "Szkło hartowane Spigen do iPhone 16 Pro", null);

    @Override
    public ProductIdentity identifyProduct(List<String> titles, String systemPrompt, ResolvedModel model) {
        calls.add("identify:" + model.model().name());
        return identity;
    }

    @Override
    public List<ExtractedFact> extractTextFacts(SourceBundle source, ProductIdentity identity, String systemPrompt,
            ResolvedModel model) {
        calls.add("text:" + source.supplierId());
        return textFacts.getOrDefault(source.supplierId(), List.of());
    }

    @Override
    public ImageReading analyseImage(String imageId, ImageBlob image, String supplierId, ProductIdentity identity,
            List<String> attributesOfInterest, String systemPrompt, ResolvedModel model) {
        calls.add("image:" + imageId);
        return imageReadings.getOrDefault(imageId,
                new ImageReading(new ImageAnalysis(ImageRole.PRODUCT_ONLY, List.of("glass")), List.of()));
    }

    @Override
    public CategoryChoice chooseCategory(ProductIdentity identity, List<Fact> facts, List<Category> candidates,
            String systemPrompt, ResolvedModel model) {
        calls.add("category");
        candidateLists.add(List.copyOf(candidates));
        return categoryChoice;
    }

    @SuppressWarnings("PMD.NullAssignment") // null means "no failure armed"
    private void clearFailure() {
        failNextDescription = null;
    }

    @Override
    public DescriptionDraft generateDescription(DescriptionPromptInput input, ResolvedModel model) {
        calls.add("description:" + model.model().name());
        descriptionInputs.add(input);
        RuntimeException failure = failNextDescription;
        if (failure != null) {
            clearFailure();
            throw failure;
        }
        if (drafts.isEmpty()) {
            throw new IllegalStateException("no draft scripted");
        }
        return drafts.poll();
    }

    @Override
    public List<String> polish(List<String> htmlTexts, String systemPrompt, String language, ResolvedModel model) {
        calls.add("polish:" + htmlTexts.size());
        return htmlTexts.stream().map(polishFunction).toList();
    }

    @SuppressWarnings("PMD.NullAssignment") // null means "no failure armed"
    private void throwArmedOfferFailure() {
        RuntimeException failure = failNextOfferCall;
        if (failure != null) {
            failNextOfferCall = null;
            throw failure;
        }
    }

    @Override
    public OfferAudit auditOffer(OfferPromptInput input, String systemPrompt, ResolvedModel model) {
        calls.add("offer-audit:" + model.model().name());
        offerInputs.add(input);
        throwArmedOfferFailure();
        return offerAudit;
    }

    @Override
    public OfferOptimization optimizeOffer(OfferPromptInput input, OfferAudit audit, String systemPrompt,
            ResolvedModel model) {
        calls.add("offer-optimization:" + model.model().name());
        offerInputs.add(input);
        throwArmedOfferFailure();
        return offerOptimization;
    }

    @Override
    public List<String> listRemoteModels(LlmEndpoint endpoint) {
        return remoteModels;
    }

    @Override
    public ProbeResult probe(ResolvedModel model) {
        return new ProbeResult(true, 42, Set.of(Capability.JSON_SCHEMA), null);
    }
}
