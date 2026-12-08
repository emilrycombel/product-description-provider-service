package pl.descgen.llm;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ResponseFormat;
import dev.langchain4j.model.chat.request.ResponseFormatType;
import dev.langchain4j.model.chat.request.json.JsonSchema;
import dev.langchain4j.model.chat.response.ChatResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryChoice;
import pl.descgen.core.common.TransientFailureException;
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
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.Provenance;
import pl.descgen.core.product.SourceBundle;
import pl.descgen.core.product.SourceField;
import tools.jackson.databind.JsonNode;

/** {@link LlmGateway} over LangChain4j's OpenAI-compatible client (OpenAI, LiteLLM, LM Studio, llama.cpp). */
public final class LangChain4jGateway implements LlmGateway {

    /** 1x1 transparent PNG used to probe vision support. */
    private static final int USER_PROMPT_CAPACITY = 4096;

    static final String PROBE_PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAA"
            + "DUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==";

    private final ChatModels models = new ChatModels();
    private final RemoteModels remoteModels;
    private final Clock clock;
    private final Duration permitWait;

    public LangChain4jGateway(Clock clock, Duration permitWait) {
        this.clock = clock;
        this.permitWait = permitWait;
        this.remoteModels = new RemoteModels();
    }

    @Override
    public ProductIdentity identifyProduct(List<String> titles, String systemPrompt, ResolvedModel model) {
        String user = "Product titles from suppliers:\n" + ModelOutput.json(titles);
        return ModelOutput.identity(call("product identification", model, systemPrompt + Contracts.IDENTITY,
                List.of(TextContent.from(user)), Schemas.identity()));
    }

    @Override
    public List<ExtractedFact> extractTextFacts(SourceBundle source, ProductIdentity identity, String systemPrompt,
            ResolvedModel model) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("product", identity.productType());
        payload.put("languageHint", source.language());
        payload.put("titles", source.titles());
        payload.put("descriptions", source.descriptions());
        String user = "Extract facts about the product from this supplier source (JSON data):\n"
                + ModelOutput.json(payload);
        JsonNode root = call("fact extraction", model, systemPrompt + Contracts.TEXT_FACTS,
                List.of(TextContent.from(user)), Schemas.textFacts());
        String language = ModelOutput.text(root, "language");
        String detected = language == null ? source.language() : language;
        return ModelOutput.facts(root, snippet -> new Provenance(source.supplierId(),
                source.titles().stream().anyMatch(t -> snippet != null && t.contains(snippet))
                        ? SourceField.TITLE : SourceField.DESCRIPTION, null, snippet, detected));
    }

    @Override
    public ImageReading analyseImage(String imageId, ImageBlob image, String supplierId, ProductIdentity identity,
            List<String> attributesOfInterest, String systemPrompt, ResolvedModel model) {
        String user = "The product sold is: " + identity.productType()
                + (identity.brand() == null ? "" : " by " + identity.brand())
                + ".\nReport only these attributes of that product: " + String.join(", ", attributesOfInterest)
                + ".\nImage id: " + imageId;
        List<Content> content = List.of(TextContent.from(user),
                ImageContent.from(Base64.getEncoder().encodeToString(image.bytes()), image.mediaType()));
        JsonNode root = call("image analysis", model, systemPrompt + Contracts.IMAGE, content, Schemas.imageReading());
        return ModelOutput.imageReading(root, supplierId, imageId);
    }

    @Override
    public CategoryChoice chooseCategory(ProductIdentity identity, List<Fact> facts, List<Category> candidates,
            String systemPrompt, ResolvedModel model) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("product", identity.productType());
        payload.put("facts", factMap(facts));
        payload.put("candidates", candidates.stream()
                .map(c -> Map.of("id", c.id().value(), "path", c.path())).toList());
        JsonNode root = call("category choice", model, systemPrompt + Contracts.CATEGORY,
                List.of(TextContent.from("Choose the Allegro category (JSON data):\n" + ModelOutput.json(payload))),
                Schemas.categoryChoice());
        return ModelOutput.categoryChoice(root);
    }

    @Override
    public DescriptionDraft generateDescription(DescriptionPromptInput input, ResolvedModel model) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("language", input.language());
        payload.put("product", factMap(input.data().facts()));
        payload.put("images", input.allowedImages().stream().map(LangChain4jGateway::imageInfo).toList());
        payload.put("dataWarnings", input.data().warnings());
        StringBuilder user = new StringBuilder(USER_PROMPT_CAPACITY).append("Product data (JSON):\n")
                .append(ModelOutput.json(payload));
        DescriptionDraft previous = input.previousDraft();
        if (input.isRepair() && previous != null) {
            user.append("\n\nYour previous answer broke these rules; return a corrected complete answer:\n- ")
                    .append(String.join("\n- ", input.repairErrors()))
                    .append("\n\nPrevious title: ").append(previous.title());
        }
        JsonNode root = call("description generation", model, input.systemPrompt() + Contracts.DESCRIPTION,
                List.of(TextContent.from(user.toString())), Schemas.description());
        return ModelOutput.description(root);
    }

    @Override
    public List<String> polish(List<String> htmlTexts, String systemPrompt, String language, ResolvedModel model) {
        String user = "Language: " + language + "\nTexts (JSON):\n" + ModelOutput.json(Map.of("texts", htmlTexts));
        return ModelOutput.polished(call("polish", model, systemPrompt + Contracts.POLISH,
                List.of(TextContent.from(user)), Schemas.polish()));
    }

    @Override
    public OfferAudit auditOffer(OfferPromptInput input, String systemPrompt, ResolvedModel model) {
        // no schema: the prompt defines a large answer, and a partial schema would invite a partial answer
        return OfferMessages.auditAnswer(call("offer audit", model, systemPrompt + Contracts.OFFER_AUDIT,
                OfferMessages.audit(input), null));
    }

    @Override
    public OfferOptimization optimizeOffer(OfferPromptInput input, OfferAudit audit, String systemPrompt,
            ResolvedModel model) {
        return OfferMessages.optimizationAnswer(call("offer optimization", model,
                systemPrompt + Contracts.OFFER_OPTIMIZATION, OfferMessages.optimization(input, audit), null));
    }

    @Override
    public List<String> listRemoteModels(LlmEndpoint endpoint) {
        return remoteModels.list(endpoint);
    }

    @Override
    // LangChain4j reports every client failure as some RuntimeException; Failures classifies them.
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public ProbeResult probe(ResolvedModel model) {
        long start = clock.millis();
        try {
            ChatRequest plain = ChatRequest.builder()
                    .messages(UserMessage.from("Reply with the single word OK."))
                    .build();
            withPermit(model, () -> models.client(model).chat(plain));
        } catch (RuntimeException e) {
            return new ProbeResult(false, clock.millis() - start, Set.of(),
                    Failures.translate("probe", e).getMessage());
        }
        long latency = clock.millis() - start;
        Set<Capability> working = EnumSet.noneOf(Capability.class);
        if (tryCall(model, List.of(TextContent.from("Return {\"texts\": [\"ok\"]}.")), Schemas.polish())) {
            working.add(model.model().capabilities().contains(Capability.JSON_SCHEMA)
                    ? Capability.JSON_SCHEMA : Capability.JSON_MODE);
        }
        if (model.model().capabilities().contains(Capability.VISION) && tryCall(model,
                List.of(TextContent.from("Return {\"texts\": [\"<the dominant colour>\"]}."),
                        ImageContent.from(PROBE_PNG, "image/png")), Schemas.polish())) {
            working.add(Capability.VISION);
        }
        return new ProbeResult(true, latency, working, null);
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private boolean tryCall(ResolvedModel model, List<Content> content, JsonSchema schema) {
        try {
            // the answer must follow the schema, not merely be JSON: a non-empty array of strings
            JsonNode texts = call("probe", model, "You answer with JSON only.", content, schema).get("texts");
            if (texts == null || !texts.isArray() || texts.isEmpty()) {
                return false;
            }
            for (JsonNode text : texts) {
                if (!text.isString()) {
                    return false;
                }
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private JsonNode call(String what, ResolvedModel model, String system, List<Content> content,
            @Nullable JsonSchema schema) {
        ChatRequest.Builder request = ChatRequest.builder()
                .messages(List.<ChatMessage>of(SystemMessage.from(system), UserMessage.from(content)))
                .responseFormat(responseFormat(model, schema));
        Double temperature = model.model().parameters().temperature();
        if (temperature != null) {
            request.temperature(temperature);
        }
        Integer maxTokens = model.model().parameters().maxOutputTokens();
        if (maxTokens != null) {
            request.maxOutputTokens(maxTokens);
        }
        ChatRequest built = request.build();
        ChatResponse response;
        try {
            response = withPermit(model, () -> models.client(model).chat(built));
        } catch (RuntimeException e) {
            throw Failures.translate(what + " with model '" + model.model().name() + "'", e);
        }
        return ModelOutput.parse(response.aiMessage().text());
    }

    private static ResponseFormat responseFormat(ResolvedModel model, @Nullable JsonSchema schema) {
        if (schema != null && model.model().capabilities().contains(Capability.JSON_SCHEMA)) {
            return ResponseFormat.builder().type(ResponseFormatType.JSON).jsonSchema(schema).build();
        }
        return ResponseFormat.JSON;
    }

    private <T> T withPermit(ResolvedModel model, Supplier<T> call) {
        Semaphore permits = models.permits(model.endpoint());
        boolean acquired;
        try {
            acquired = permits.tryAcquire(permitWait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransientFailureException("interrupted while waiting for endpoint " + model.endpoint().name(), e);
        }
        if (!acquired) {
            throw new TransientFailureException("endpoint " + model.endpoint().name() + " is busy");
        }
        try {
            return call.get();
        } finally {
            permits.release();
        }
    }

    static Map<String, Object> factMap(List<Fact> facts) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Fact fact : facts) {
            out.put(fact.key(), fact.values().size() == 1 && fact.unit() == null ? fact.firstValue()
                    : fact.unit() == null ? fact.values() : fact.displayValue());
        }
        return out;
    }

    private static Map<String, Object> imageInfo(ProductImage image) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", image.id());
        if (image.analysis() != null) {
            out.put("role", image.analysis().role().name());
            out.put("depicts", image.analysis().depicts());
        }
        return out;
    }
}
