package pl.descgen.ui;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import org.springframework.web.multipart.MultipartFile;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.RawJson;
import pl.descgen.core.description.HtmlPolicy;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferSubmission;
import pl.descgen.core.product.SourceImage;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Conversions between the offer pages and the core: form fields in, display-ready structures out. */
final class UiOffers {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final JsonMapper PRETTY = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
    private static final HtmlPolicy HTML = new HtmlPolicy();

    private UiOffers() {
    }

    /**
     * One description item for display.
     *
     * @param type    TEXT or IMAGE
     * @param content HTML of a TEXT item, URL of an IMAGE item
     * @param safe    true when the HTML passes Allegro's whitelist and can be shown rendered
     */
    record Item(String type, String content, boolean safe) {

        static Item of(String type, String content) {
            return new Item(type, content, "TEXT".equals(type) && HTML.violations(content).isEmpty());
        }
    }

    static OfferSubmission submission(OfferUiController.OfferForm form, List<MultipartFile> files)
            throws IOException {
        String offerId = form.offerId();
        String title = form.title();
        if (offerId == null || offerId.isBlank() || title == null || title.isBlank()) {
            throw new InvalidInputException("offer id and title are required");
        }
        List<SourceImage> images = new ArrayList<>();
        String urls = form.imageUrls();
        if (urls != null) {
            for (String line : urls.lines().map(String::strip).filter(l -> !l.isEmpty()).toList()) {
                try {
                    images.add(SourceImage.ofUrl(URI.create(line)));
                } catch (IllegalArgumentException e) {
                    throw new InvalidInputException("INVALID_INPUT", "not a URL: " + line, e);
                }
            }
        }
        for (MultipartFile file : files) {
            if (!file.isEmpty()) {
                images.add(new SourceImage(null, Base64.getEncoder().encodeToString(file.getBytes()),
                        file.getContentType() == null ? "application/octet-stream" : file.getContentType(), null));
            }
        }
        String productId = form.productId();
        return new OfferSubmission(ExternalId.of(offerId.strip()), title, description(form.description()), images,
                form.category(), optionalJson(form.parameters(), "parameters"),
                optionalJson(form.keywordEvidence(), "keyword evidence"), null, null,
                productId == null || productId.isBlank() ? null : ExternalId.of(productId.strip()),
                models(form.auditModel(), form.optimizationModel()), Boolean.TRUE.equals(form.force()));
    }

    static ModelSelection models(@Nullable String audit, @Nullable String optimization) {
        Map<LlmStage, String> out = new EnumMap<>(LlmStage.class);
        if (audit != null && !audit.isBlank()) {
            out.put(LlmStage.OFFER_AUDIT, audit.strip());
        }
        if (optimization != null && !optimization.isBlank()) {
            out.put(LlmStage.OFFER_OPTIMIZATION, optimization.strip());
        }
        return new ModelSelection(out);
    }

    /** The description field: Allegro's JSON, or plain HTML taken as one text section; empty is no sections. */
    static RawJson description(@Nullable String text) {
        String value = text == null ? "" : text.strip();
        if (value.isEmpty()) {
            return new RawJson("{\"sections\":[]}");
        }
        if (!value.startsWith("{")) {
            Map<String, Object> item = new TreeMap<>(Map.of("type", "TEXT", "content", value));
            return new RawJson(MAPPER.writeValueAsString(Map.of("sections", List.of(Map.of("items", List.of(item))))));
        }
        JsonNode node = parse(value, "description");
        if (!node.isObject() || !node.path("sections").isArray()) {
            throw new InvalidInputException("description must be {\"sections\": [{\"items\": [...]}]} or HTML");
        }
        return new RawJson(MAPPER.writeValueAsString(sorted(node)));
    }

    private static @Nullable RawJson optionalJson(@Nullable String text, String what) {
        if (text == null || text.isBlank()) {
            return null;
        }
        return new RawJson(MAPPER.writeValueAsString(sorted(parse(text.strip(), what))));
    }

    private static JsonNode parse(String text, String what) {
        try {
            return MAPPER.readTree(text);
        } catch (JacksonException e) {
            throw new InvalidInputException("INVALID_INPUT", what + " is not valid JSON: " + e.getOriginalMessage(), e);
        }
    }

    private static Object sorted(JsonNode node) {
        if (node.isObject()) {
            Map<String, Object> out = new TreeMap<>();
            node.properties().forEach(e -> out.put(e.getKey(), sorted(e.getValue())));
            return out;
        }
        if (node.isArray()) {
            List<Object> out = new ArrayList<>();
            node.forEach(child -> out.add(sorted(child)));
            return out;
        }
        return node;
    }

    static String pretty(RawJson json) {
        return PRETTY.writeValueAsString(MAPPER.readTree(json.json()));
    }

    /** Sections of an Allegro description object; items of an unexpected shape are skipped. */
    static List<List<Item>> sections(RawJson description) {
        List<List<Item>> out = new ArrayList<>();
        for (JsonNode section : MAPPER.readTree(description.json()).path("sections")) {
            List<Item> items = new ArrayList<>();
            for (JsonNode item : section.path("items")) {
                String type = item.path("type").asString("");
                String content = item.path("IMAGE".equals(type) ? "url" : "content").asString("");
                items.add(Item.of(type, content));
            }
            out.add(items);
        }
        return out;
    }

    static List<List<Item>> sections(List<OfferOptimization.Section> proposed) {
        return proposed.stream().map(s -> s.items().stream().map(i -> Item.of(i.type(), i.content())).toList())
                .toList();
    }
}
