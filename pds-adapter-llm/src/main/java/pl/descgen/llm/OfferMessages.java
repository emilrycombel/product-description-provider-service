package pl.descgen.llm;

import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.RawJson;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferContent;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferPromptInput;
import pl.descgen.core.product.Fact;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The offer audit and optimization calls: the input object their prompts describe, the images after it,
 * and the fields the service reads from the answers.
 */
final class OfferMessages {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final int MAX_SCORE = 100;

    private OfferMessages() {
    }

    /** The auditor's input object, then each visible image after a line naming its position. */
    static List<Content> audit(OfferPromptInput input) {
        OfferContent c = input.content();
        Map<String, @Nullable Object> payload = new LinkedHashMap<>();
        payload.put("offerId", input.offerId().value());
        payload.put("category", c.category());
        payload.put("title", c.title());
        payload.put("description", tree(c.description()));
        payload.put("images", images(input));
        payload.put("parameters", tree(c.parameters()));
        payload.put("product", product(input.productFacts()));
        payload.put("referenceImages", List.of());
        payload.put("keywordEvidence", tree(c.keywordEvidence()));
        payload.put("performance", tree(c.performance()));
        payload.put("gpsr", tree(c.gpsr()));
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("auditDate", input.date().toString());
        context.put("marketplace", "allegro.pl");
        context.put("jurisdiction", "PL");
        context.put("sourcePrecedence", "product > offer text");
        payload.put("auditContext", context);
        return withImages("Audit this Allegro offer (input JSON):\n" + MAPPER.writeValueAsString(payload), input);
    }

    /** The optimizer's input object, carrying the audit, then each visible image. */
    static List<Content> optimization(OfferPromptInput input, OfferAudit audit) {
        OfferContent c = input.content();
        Map<String, @Nullable Object> current = new LinkedHashMap<>();
        current.put("name", c.title());
        current.put("description", tree(c.description()));
        current.put("images", images(input));
        current.put("parameters", tree(c.parameters()));
        current.put("category", c.category());
        Map<String, @Nullable Object> payload = new LinkedHashMap<>();
        payload.put("offerId", input.offerId().value());
        payload.put("currentOffer", current);
        payload.put("audit", tree(audit.result()));
        payload.put("product", product(input.productFacts()));
        payload.put("keywordEvidence", tree(c.keywordEvidence()));
        payload.put("referenceImages", List.of());
        payload.put("gpsr", tree(c.gpsr()));
        payload.put("optimizationScope", scope(audit.recommendedAction()));
        return withImages("Optimise this audited Allegro offer (input JSON):\n" + MAPPER.writeValueAsString(payload),
                input);
    }

    static String scope(String recommendedAction) {
        return switch (recommendedAction) {
            case "IMPROVE_TITLE" -> "TITLE_ONLY";
            case "IMPROVE_DESCRIPTION" -> "DESCRIPTION_ONLY";
            case "IMPROVE_IMAGES" -> "IMAGES_ONLY";
            case "KEEP" -> "NONE";
            default -> "MULTIPLE";
        };
    }

    private static List<Content> withImages(String text, OfferPromptInput input) {
        List<Content> out = new ArrayList<>();
        out.add(TextContent.from(text));
        for (OfferPromptInput.Image image : input.images()) {
            ImageBlob pixels = image.pixels();
            if (pixels != null) {
                out.add(TextContent.from("Image at position " + image.position() + " (" + image.reference() + "):"));
                out.add(ImageContent.from(Base64.getEncoder().encodeToString(pixels.bytes()), pixels.mediaType()));
            }
        }
        return out;
    }

    private static List<Map<String, @Nullable Object>> images(OfferPromptInput input) {
        List<Map<String, @Nullable Object>> out = new ArrayList<>();
        for (OfferPromptInput.Image image : input.images()) {
            Map<String, @Nullable Object> entry = new LinkedHashMap<>();
            entry.put("url", image.reference());
            entry.put("position", image.position());
            entry.put("pixelsAttached", image.pixels() != null);
            entry.put("unavailableReason", image.unavailableReason());
            out.add(entry);
        }
        return out;
    }

    /** The facts as one JSON object, or JSON null without a linked product. */
    private static @Nullable Object product(List<Fact> facts) {
        if (facts.isEmpty()) {
            return null;
        }
        return LangChain4jGateway.factMap(facts);
    }

    private static @Nullable JsonNode tree(@Nullable RawJson json) {
        return json == null ? null : MAPPER.readTree(json.json());
    }

    // ---- answers ----

    static OfferAudit auditAnswer(JsonNode root) {
        // the gallery score alone may be null: it needs every image inspected
        return new OfferAudit(raw(root), score(root, "quality_score", true), score(root, "title_score", true),
                score(root, "description_score", true), optionalScore(root, "gallery_score"),
                required(root, "classification"), required(root, "recommended_action"),
                required(root, "score_scope"));
    }

    static OfferOptimization optimizationAnswer(JsonNode root) {
        JsonNode description = root.get("proposed_description");
        List<OfferOptimization.Section> sections = description == null || description.isNull()
                ? null : sections(description);
        return new OfferOptimization(raw(root), required(root, "action"), ModelOutput.text(root, "proposed_title"),
                sections);
    }

    private static List<OfferOptimization.Section> sections(JsonNode description) {
        JsonNode sections = description.get("sections");
        if (!description.isObject() || sections == null || !sections.isArray()) {
            throw new TransientFailureException("proposed_description must be {\"sections\": [...]} or null");
        }
        List<OfferOptimization.Section> out = new ArrayList<>();
        for (JsonNode section : sections) {
            JsonNode items = section.get("items");
            if (items == null || !items.isArray()) {
                throw new TransientFailureException("every proposed description section needs an items array");
            }
            List<OfferOptimization.Item> parsed = new ArrayList<>();
            for (JsonNode item : items) {
                String type = String.valueOf(ModelOutput.text(item, "type"));
                String content = ModelOutput.text(item, "IMAGE".equals(type) ? "url" : "content");
                parsed.add(new OfferOptimization.Item(type, content == null ? "" : content));
            }
            out.add(new OfferOptimization.Section(parsed));
        }
        return out;
    }

    private static RawJson raw(JsonNode root) {
        return new RawJson(MAPPER.writeValueAsString(root));
    }

    private static String required(JsonNode root, String field) {
        String value = ModelOutput.text(root, field);
        if (value == null) {
            throw new TransientFailureException("model answer has no \"" + field + "\"");
        }
        return value;
    }

    private static @Nullable Integer optionalScore(JsonNode root, String field) {
        JsonNode value = root.get(field);
        return value == null || value.isNull() ? null : score(root, field, false);
    }

    private static int score(JsonNode root, String field, boolean required) {
        JsonNode value = root.get(field);
        if (value == null || !value.isNumber()) {
            throw new TransientFailureException("model answer has no numeric \"" + field + "\""
                    + (required ? "" : " (null is allowed)"));
        }
        int score = (int) Math.round(value.asDouble());
        if (score < 0 || score > MAX_SCORE) {
            throw new TransientFailureException("\"" + field + "\" must be 0 to " + MAX_SCORE + ", was " + score);
        }
        return score;
    }
}
