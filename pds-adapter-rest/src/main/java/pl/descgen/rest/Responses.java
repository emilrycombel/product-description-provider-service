package pl.descgen.rest;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryNode;
import pl.descgen.core.description.Description;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.description.DescriptionSummary;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.in.DescriptionView;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.product.StructuredDataSummary;
import pl.descgen.core.prompt.EffectivePrompt;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptImportReport;
import pl.descgen.core.prompt.PromptVersion;
import pl.descgen.core.template.CollectionTemplate;

/**
 * Response bodies as ordered maps: plain JSON with HAL {@code _links}. Domain value types become
 * strings here, so clients never see internal wrapper shapes.
 */
final class Responses {

    static final String API = "/api/v1";

    private Responses() {
    }

    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    static String product(String externalId) {
        return API + "/products/" + encode(externalId);
    }

    static Map<String, @Nullable Object> links(Object... relAndLink) {
        Map<String, @Nullable Object> links = new LinkedHashMap<>();
        for (int i = 0; i < relAndLink.length; i += 2) {
            links.put((String) relAndLink[i], relAndLink[i + 1]);
        }
        return links;
    }

    static Map<String, @Nullable Object> ticket(JobTicket ticket) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("jobId", ticket.jobId());
        out.put("status", ticket.status());
        out.put("reused", ticket.reused());
        out.put("_links", links("job", Dtos.Link.to(API + "/jobs/" + ticket.jobId())));
        return out;
    }

    static Map<String, @Nullable Object> job(Job job) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("id", job.id());
        out.put("type", job.type());
        out.put("externalId", job.externalId() == null ? null : job.externalId().value());
        out.put("status", job.status());
        out.put("attempts", job.attempts());
        out.put("error", job.error());
        out.put("createdAt", job.createdAt());
        out.put("finishedAt", job.finishedAt());
        Map<String, @Nullable Object> links = links("self", Dtos.Link.to(API + "/jobs/" + job.id()));
        if (job.resultRef() != null) {
            links.put("result", Dtos.Link.to(job.resultRef()));
        }
        out.put("_links", links);
        return out;
    }

    static Map<String, @Nullable Object> structuredData(StructuredData data, Map<String, String> galleryUrls) {
        String base = product(data.externalId().value());
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("externalId", data.externalId().value());
        out.put("version", data.version());
        out.put("categoryId", data.categoryId() == null ? null : data.categoryId().value());
        out.put("needsCategory", data.needsCategory());
        out.put("contentHash", data.contentHash());
        out.put("facts", data.facts());
        out.put("conflicts", data.conflicts());
        out.put("images", data.images().stream().map(i -> image(i, galleryUrls.get(i.id()))).toList());
        out.put("warnings", data.warnings());
        out.put("models", data.models());
        out.put("createdAt", data.createdAt());
        out.put("_links", links(
                "self", Dtos.Link.to(base + "/structured-data/versions/" + data.version()),
                "latest", Dtos.Link.to(base + "/structured-data"),
                "description", Dtos.Link.to(base + "/description")));
        return out;
    }

    private static Map<String, @Nullable Object> image(ProductImage image, @Nullable String galleryUrl) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("id", image.id());
        out.put("role", image.analysis() == null ? null : image.analysis().role());
        out.put("depicts", image.analysis() == null ? List.of() : image.analysis().depicts());
        out.put("width", image.width());
        out.put("height", image.height());
        out.put("mediaType", image.mediaType());
        out.put("sourceUrls", image.sourceUrls());
        out.put("galleryUrl", galleryUrl);
        out.put("allowedInDescription", image.allowedInDescription());
        return out;
    }

    /** Allegro-shaped sections; images use gallery URLs when known, image ids otherwise. */
    static List<Map<String, @Nullable Object>> allegroSections(List<DescriptionSection> sections,
            Map<String, String> urls) {
        List<Map<String, @Nullable Object>> out = new ArrayList<>();
        for (DescriptionSection section : sections) {
            List<Map<String, @Nullable Object>> items = new ArrayList<>();
            for (DescriptionItem item : section.items()) {
                Map<String, @Nullable Object> json = new LinkedHashMap<>();
                if (item instanceof DescriptionItem.Text text) {
                    json.put("type", "TEXT");
                    json.put("content", text.html());
                } else if (item instanceof DescriptionItem.Image image) {
                    json.put("type", "IMAGE");
                    String url = urls.get(image.imageId());
                    json.put(url == null ? "imageId" : "url", url == null ? image.imageId() : url);
                }
                items.add(json);
            }
            out.add(Map.of("items", items));
        }
        return out;
    }

    static Map<String, @Nullable Object> description(DescriptionView view) {
        Description d = view.description();
        String base = product(d.externalId().value());
        String self = base + "/description/versions/" + d.version();
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("externalId", d.externalId().value());
        out.put("version", d.version());
        out.put("versionCount", view.versionCount());
        out.put("status", "READY");
        out.put("language", d.language());
        out.put("stale", view.stale());
        out.put("structuredDataVersion", d.structuredDataVersion());
        out.put("structuredDataHash", d.structuredDataHash());
        out.put("title", d.title());
        out.put("titleLength", d.titleLength());
        out.put("description", Map.of("sections", allegroSections(d.sections(), view.galleryUrls())));
        List<Map<String, @Nullable Object>> meta = new ArrayList<>();
        for (int i = 0; i < d.sections().size(); i++) {
            DescriptionSection s = d.sections().get(i);
            Map<String, @Nullable Object> m = new LinkedHashMap<>();
            m.put("index", i);
            m.put("sectionKey", s.sectionKey());
            m.put("kind", s.kind());
            m.put("featureKey", s.featureKey());
            m.put("sourceFacts", s.sourceFacts());
            meta.add(m);
        }
        out.put("sectionMeta", meta);
        out.put("gpsr", d.gpsr());
        out.put("validationWarnings", d.warnings());
        Map<String, @Nullable Object> generation = new LinkedHashMap<>();
        generation.put("promptVersion", d.promptLabel());
        generation.put("models", d.generation().models());
        generation.put("polished", d.generation().polished());
        generation.put("fromTemplate", d.generation().fromTemplate());
        generation.put("repairTurns", d.generation().repairTurns());
        out.put("generation", generation);
        out.put("createdAt", d.createdAt());
        Map<String, @Nullable Object> links = links(
                "self", Dtos.Link.to(self),
                "describedby", new Dtos.Link(base + "/structured-data/versions/" + d.structuredDataVersion(),
                        "structured-data", "application/json"),
                "latest", Dtos.Link.to(base + "/description"),
                "versions", Dtos.Link.to(base + "/description/versions"),
                "alternate", List.of(new Dtos.Link(self + "?format=allegro", "allegro", "application/json"),
                        new Dtos.Link(self + "?format=html", "html", "text/html")));
        if (view.stale()) {
            links.put("latest-structured-data", Dtos.Link.to(base + "/structured-data/versions/"
                    + view.latestStructuredDataVersion()));
        }
        if (d.templateId() != null) {
            links.put("template", Dtos.Link.to(API + "/templates/" + d.templateId()));
        }
        out.put("_links", links);
        return out;
    }

    static Map<String, @Nullable Object> endpoint(LlmEndpoint e) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("name", e.name());
        out.put("provider", e.provider());
        out.put("baseUrl", e.baseUrl().toString());
        out.put("hasApiKey", e.apiKey() != null);
        out.put("extraHeaderNames", e.extraHeaders().keySet().stream().sorted().toList());
        out.put("timeoutSeconds", e.timeout().toSeconds());
        out.put("maxConcurrency", e.maxConcurrency());
        out.put("version", e.version());
        out.put("_links", links("self", Dtos.Link.to(API + "/llm-endpoints/" + e.name()),
                "remote-models", Dtos.Link.to(API + "/llm-endpoints/" + e.name() + "/remote-models")));
        return out;
    }

    static Map<String, @Nullable Object> model(LlmModel m) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("name", m.name());
        out.put("endpoint", m.endpointName());
        out.put("remoteModelId", m.remoteModelId());
        out.put("temperature", m.parameters().temperature());
        out.put("maxOutputTokens", m.parameters().maxOutputTokens());
        out.put("maxRetries", m.parameters().maxRetries());
        out.put("capabilities", m.capabilities().stream().map(Enum::name).sorted().toList());
        out.put("version", m.version());
        out.put("_links", links("self", Dtos.Link.to(API + "/llm-models/" + m.name()),
                "endpoint", Dtos.Link.to(API + "/llm-endpoints/" + m.endpointName())));
        return out;
    }

    static Map<String, @Nullable Object> prompt(Prompt p) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("name", p.name());
        out.put("stage", p.stage());
        out.put("isDefault", p.isDefault());
        out.put("_links", links("versions", Dtos.Link.to(API + "/prompts/" + p.name() + "/versions")));
        return out;
    }

    static Map<String, @Nullable Object> promptVersion(PromptVersion v) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("prompt", v.promptName());
        out.put("version", v.version());
        out.put("label", v.label());
        out.put("body", v.body());
        out.put("createdAt", v.createdAt());
        out.put("_links", links("self", Dtos.Link.to(API + "/prompts/" + v.promptName() + "/versions/" + v.version())));
        return out;
    }

    static Map<String, @Nullable Object> effectivePrompt(EffectivePrompt e) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("prompt", e.version().label());
        out.put("isDefault", e.isDefault());
        out.put("inheritedFrom", e.inheritedFrom() == null ? null : e.inheritedFrom().value());
        out.put("walked", e.walked().stream().map(c -> c.value()).toList());
        out.put("body", e.version().body());
        return out;
    }

    static Map<String, @Nullable Object> category(Category c) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("id", c.id().value());
        out.put("parentId", c.parentId() == null ? null : c.parentId().value());
        out.put("name", c.name());
        out.put("path", c.path());
        out.put("leaf", c.leaf());
        out.put("retired", c.retired());
        return out;
    }

    /** Endpoints, models and stage defaults in the shape the PUT endpoints take; never keys or header values. */
    static Map<String, @Nullable Object> llmConfiguration(List<LlmEndpoint> endpoints, List<LlmModel> models,
            Map<LlmStage, String> defaults) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("endpoints", endpoints.stream().map(e -> withoutLinks(endpoint(e))).toList());
        out.put("models", models.stream().map(m -> withoutLinks(model(m))).toList());
        Map<String, String> stageDefaults = new LinkedHashMap<>();
        for (LlmStage stage : LlmStage.values()) {
            String model = defaults.get(stage);
            if (model != null) {
                stageDefaults.put(stage.name(), model);
            }
        }
        out.put("stageDefaults", stageDefaults);
        return out;
    }

    private static Map<String, @Nullable Object> withoutLinks(Map<String, @Nullable Object> resource) {
        resource.remove("_links");
        resource.remove("version");
        return resource;
    }

    static Map<String, @Nullable Object> promptImport(PromptImportReport report) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("created", report.created());
        out.put("versionsAdded", report.versionsAdded());
        out.put("defaults", report.defaults());
        out.put("assignments", report.assignments());
        out.put("skippedCategories", report.skippedCategories());
        return out;
    }

    static Map<String, @Nullable Object> categoryNode(CategoryNode node) {
        Map<String, @Nullable Object> out = category(node.category());
        out.put("children", node.children());
        return out;
    }

    static Map<String, @Nullable Object> structuredVersions(String externalId, List<StructuredDataSummary> versions) {
        String base = product(externalId) + "/structured-data/versions/";
        List<Map<String, @Nullable Object>> items = new ArrayList<>();
        for (StructuredDataSummary v : versions) {
            Map<String, @Nullable Object> m = new LinkedHashMap<>();
            m.put("version", v.version());
            m.put("createdAt", v.createdAt());
            m.put("categoryId", v.categoryId() == null ? null : v.categoryId().value());
            m.put("facts", v.facts());
            m.put("conflicts", v.conflicts());
            m.put("warnings", v.warnings());
            m.put("_links", links("self", Dtos.Link.to(base + v.version())));
            items.add(m);
        }
        return history(externalId, items);
    }

    static Map<String, @Nullable Object> descriptionVersions(String externalId, List<DescriptionSummary> versions) {
        String base = product(externalId);
        List<Map<String, @Nullable Object>> items = new ArrayList<>();
        for (DescriptionSummary v : versions) {
            Map<String, @Nullable Object> m = new LinkedHashMap<>();
            m.put("version", v.version());
            m.put("createdAt", v.createdAt());
            m.put("title", v.title());
            m.put("language", v.language());
            m.put("structuredDataVersion", v.structuredDataVersion());
            m.put("promptVersion", v.promptLabel());
            m.put("templateId", v.templateId());
            m.put("_links", links("self", Dtos.Link.to(base + "/description/versions/" + v.version()),
                    "describedby", Dtos.Link.to(base + "/structured-data/versions/" + v.structuredDataVersion())));
            items.add(m);
        }
        return history(externalId, items);
    }

    private static Map<String, @Nullable Object> history(String externalId, List<Map<String, @Nullable Object>> items) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("externalId", externalId);
        out.put("count", items.size());
        out.put("versions", items);
        return out;
    }

    static Map<String, @Nullable Object> template(CollectionTemplate t) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        out.put("id", t.id());
        out.put("fingerprint", t.fingerprint());
        out.put("version", t.version());
        out.put("categoryId", t.categoryId().value());
        out.put("titleTemplate", t.titleTemplate());
        out.put("placeholderKeys", t.placeholderKeys().stream().sorted().toList());
        out.put("description", Map.of("sections", allegroSections(t.sections(), Map.of())));
        out.put("retired", t.retired());
        out.put("createdAt", t.createdAt());
        return out;
    }

    static Map<String, URI> displayUrls(StructuredData data, Map<String, String> galleryUrls) {
        Map<String, URI> out = new LinkedHashMap<>();
        for (ProductImage image : data.images()) {
            String gallery = galleryUrls.get(image.id());
            if (gallery != null) {
                out.put(image.id(), URI.create(gallery));
            } else if (!image.sourceUrls().isEmpty()) {
                out.put(image.id(), image.sourceUrls().get(0));
            }
        }
        return out;
    }
}
