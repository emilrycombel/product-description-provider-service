package pl.descgen.ui;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.DomainException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.description.Description;
import pl.descgen.core.description.DescriptionSummary;
import pl.descgen.core.description.HtmlRenderer;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmImportReport;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.port.in.CategoryAdministration;
import pl.descgen.core.port.in.DescriptionUseCases;
import pl.descgen.core.port.in.DescriptionView;
import pl.descgen.core.port.in.JobQueries;
import pl.descgen.core.port.in.LlmAdministration;
import pl.descgen.core.port.in.PromptAdministration;
import pl.descgen.core.port.in.StructuredDataUseCases;
import pl.descgen.core.port.in.TemplateAdministration;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.product.StructuredDataSummary;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptImportReport;
import pl.descgen.core.prompt.PromptVersion;
import pl.descgen.core.template.CollectionTemplate;

/**
 * Admin pages. Forms post and redirect (they work without JavaScript); htmx only enhances the
 * model test button. Errors from the domain come back as a flash message on the same page.
 */
@Controller
@RequestMapping("/admin")
public class AdminUiController {

    private static final String MESSAGE = "message";
    private static final String ERROR = "error";
    static final int SEARCH_LIMIT = 100;
    static final int PAGE_SIZE = 50;
    private static final String TEMPLATE_LANGUAGE = "pl-PL";

    private final LlmAdministration llm;
    private final PromptAdministration prompts;
    private final CategoryAdministration categories;
    private final StructuredDataUseCases structured;
    private final DescriptionUseCases descriptions;
    private final TemplateAdministration templates;
    private final JobQueries jobs;
    private final HtmlRenderer renderer = new HtmlRenderer();

    public AdminUiController(LlmAdministration llm, PromptAdministration prompts, CategoryAdministration categories,
            StructuredDataUseCases structured, DescriptionUseCases descriptions, TemplateAdministration templates,
            JobQueries jobs) {
        this.llm = llm;
        this.prompts = prompts;
        this.categories = categories;
        this.structured = structured;
        this.descriptions = descriptions;
        this.templates = templates;
        this.jobs = jobs;
    }

    @GetMapping({"", "/"})
    public String home(Model model) {
        model.addAttribute("jobs", jobs.recent(20));
        model.addAttribute("templates", templates.templates(20, 0));
        return "admin/home";
    }

    // ---- LLM ----

    /** The Models page; {@code endpoint} or {@code model} opens that one in its form for editing. */
    @GetMapping("/llm")
    public String llm(@RequestParam(required = false) @Nullable String endpoint,
            @RequestParam(required = false) @Nullable String model, Model page) {
        page.addAttribute("endpoints", llm.endpoints());
        page.addAttribute("models", llm.models());
        page.addAttribute("defaults", llm.stageDefaults());
        page.addAttribute("providers", LlmProvider.values());
        page.addAttribute("stages", LlmStage.values());
        page.addAttribute("capabilities", Capability.values());
        if (endpoint != null) {
            LlmEndpoint edited = llm.endpoint(endpoint);
            page.addAttribute("editEndpoint", edited);
            // names only: header values may be secrets, and a name without a value keeps the stored one
            page.addAttribute("editHeaders", edited.extraHeaders().keySet().stream().sorted()
                    .map(name -> name + ":").collect(java.util.stream.Collectors.joining("\n")));
        }
        if (model != null) {
            page.addAttribute("editModel", llm.model(model));
        }
        return "admin/llm";
    }

    /**
     * The endpoint form apart from name and provider. Fields left out are null; an empty key keeps the
     * stored key, and so does a header name without a value.
     *
     * @param baseUrl        base URL, or empty for the provider's default
     * @param apiKey         new key, or empty to keep the stored one
     * @param timeoutSeconds per-call timeout, 120 when left out
     * @param maxConcurrency parallel calls, 1 when left out
     * @param extraHeaders   {@code Name: value} lines, or null (a form without the field) to keep the headers
     */
    public record EndpointSettings(@Nullable String baseUrl, @Nullable String apiKey, @Nullable Integer timeoutSeconds,
            @Nullable Integer maxConcurrency, @Nullable String extraHeaders) {
    }

    @PostMapping("/llm/endpoints")
    public String saveEndpoint(@RequestParam String name, @RequestParam LlmProvider provider,
            @ModelAttribute EndpointSettings form, RedirectAttributes flash) {
        String baseUrl = form.baseUrl();
        String url = baseUrl == null || baseUrl.isBlank() ? provider.defaultBaseUrl().orElse("") : baseUrl.strip();
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("INVALID_INPUT", "base URL is not a valid URL: " + url, e);
        }
        Optional<LlmEndpoint> stored = llm.endpoints().stream().filter(e -> e.name().equals(name)).findFirst();
        // a blank key field keeps the stored key, as in the REST API
        String apiKey = form.apiKey();
        ApiKey key = apiKey == null || apiKey.isBlank() ? stored.map(LlmEndpoint::apiKey).orElse(null)
                : new ApiKey(apiKey);
        Map<String, String> storedHeaders = stored.map(LlmEndpoint::extraHeaders).orElse(Map.of());
        String headerLines = form.extraHeaders();
        llm.saveEndpoint(new LlmEndpoint(name, provider, uri, key,
                headerLines == null ? storedHeaders : headers(headerLines, storedHeaders),
                Duration.ofSeconds(Objects.requireNonNullElse(form.timeoutSeconds(), 120)),
                Objects.requireNonNullElse(form.maxConcurrency(), 1), 0));
        flash.addFlashAttribute(MESSAGE, "Endpoint " + name + " saved");
        return "redirect:/admin/llm";
    }

    /**
     * Extra headers from the form, one {@code Name: value} per line. A name without a value keeps the
     * value stored for it, so an edit need not repeat secrets; a header left out is no longer sent.
     */
    static Map<String, String> headers(String lines, Map<String, String> stored) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : lines.lines().map(String::strip).filter(l -> !l.isEmpty()).toList()) {
            int colon = line.indexOf(':');
            String name = (colon < 0 ? line : line.substring(0, colon)).strip();
            String value = colon < 0 ? "" : line.substring(colon + 1).strip();
            String resolved = value.isEmpty() ? stored.get(name) : value;
            if (name.isEmpty() || resolved == null) {
                throw new InvalidInputException("INVALID_INPUT",
                        "write each extra header as Name: value (a new header needs a value): " + line);
            }
            out.put(name, resolved);
        }
        return out;
    }

    @PostMapping("/llm/endpoints/{name}/delete")
    public String deleteEndpoint(@PathVariable String name, RedirectAttributes flash) {
        llm.deleteEndpoint(name);
        flash.addFlashAttribute(MESSAGE, "Endpoint " + name + " deleted");
        return "redirect:/admin/llm";
    }

    @GetMapping("/llm/endpoints/{name}/remote-models")
    public String remoteModels(@PathVariable String name, Model model) {
        model.addAttribute("remoteModels", llm.remoteModels(name));
        model.addAttribute("endpoint", name);
        return "admin/fragments :: remoteModels";
    }

    @PostMapping("/llm/models")
    public String saveModel(@RequestParam String name, @RequestParam String endpoint,
            @RequestParam String remoteModelId, @RequestParam(required = false) @Nullable Double temperature,
            @RequestParam(required = false) @Nullable Integer maxOutputTokens,
            @RequestParam(defaultValue = "1") int maxRetries,
            @RequestParam(required = false) @Nullable Capability[] capabilities, RedirectAttributes flash) {
        Set<Capability> caps = capabilities == null ? EnumSet.noneOf(Capability.class)
                : EnumSet.copyOf(Arrays.asList(capabilities));
        llm.saveModel(new LlmModel(name, endpoint, remoteModelId,
                new ModelParameters(temperature, maxOutputTokens, maxRetries),
                caps, 0));
        flash.addFlashAttribute(MESSAGE, "Model " + name + " saved");
        return "redirect:/admin/llm";
    }

    @PostMapping("/llm/models/{name}/delete")
    public String deleteModel(@PathVariable String name, RedirectAttributes flash) {
        llm.deleteModel(name);
        flash.addFlashAttribute(MESSAGE, "Model " + name + " deleted");
        return "redirect:/admin/llm";
    }

    @PostMapping("/llm/models/{name}/test")
    public String testModel(@PathVariable String name, Model model) {
        model.addAttribute("probe", llm.probe(name));
        return "admin/fragments :: probe";
    }

    /** One form for every stage: each select is named after its stage, empty clears it. */
    @PostMapping("/llm/defaults")
    public String setDefaults(@RequestParam Map<String, String> form, RedirectAttributes flash) {
        Map<LlmStage, Optional<String>> changes = new EnumMap<>(LlmStage.class);
        for (LlmStage stage : LlmStage.values()) {
            String model = form.get(stage.name());
            if (model != null) {
                changes.put(stage, model.isBlank() ? Optional.empty() : Optional.of(model));
            }
        }
        llm.setStageDefaults(changes);
        flash.addFlashAttribute(MESSAGE, "Stage defaults saved");
        return "redirect:/admin/llm";
    }

    /** Imports a models configuration file; a file that could only be imported in part changes nothing. */
    @PostMapping("/llm/import")
    public String importLlmConfig(@RequestParam("file") MultipartFile file, RedirectAttributes flash)
            throws IOException {
        LlmImportReport report;
        try (InputStream in = file.getInputStream()) {
            report = llm.importFrom(in);
        }
        flash.addFlashAttribute(MESSAGE, importSummary(report));
        return "redirect:/admin/llm";
    }

    static String importSummary(LlmImportReport report) {
        String kept = report.kept().isEmpty() ? ""
                : "; already here, kept as they are: " + String.join(", ", report.kept());
        String secrets = report.secretsToEnter().isEmpty() ? ""
                : "; not in the file, enter them by editing the endpoint: "
                        + String.join(", ", report.secretsToEnter());
        return "Imported: " + report.endpointsCreated().size() + " endpoint(s), " + report.modelsCreated().size()
                + " model(s), " + report.defaultsSet().size() + " stage default(s)" + kept + secrets;
    }

    // ---- prompts ----

    @GetMapping("/prompts")
    public String prompts(Model model) {
        List<Prompt> list = prompts.prompts();
        Map<String, List<PromptVersion>> versions = new LinkedHashMap<>();
        list.forEach(p -> versions.put(p.name(), prompts.versions(p.name()).reversed()));
        model.addAttribute("prompts", list);
        model.addAttribute("versions", versions);
        model.addAttribute("stages", LlmStage.values());
        return "admin/prompts";
    }

    /** Imports a file from the prompt export; a file that could only be imported in part changes nothing. */
    @PostMapping("/prompts/import")
    public String importPrompts(@RequestParam("file") MultipartFile file, RedirectAttributes flash) throws IOException {
        PromptImportReport report;
        try (InputStream in = file.getInputStream()) {
            report = prompts.importFrom(in);
        }
        String created = report.created().isEmpty() ? "" : "; created " + String.join(", ", report.created());
        String skipped = report.skippedCategories().isEmpty() ? ""
                : "; categories not found here: " + String.join(", ", report.skippedCategories());
        flash.addFlashAttribute(MESSAGE, "Imported: " + report.versionsAdded() + " new version(s), "
                + report.assignments() + " category assignment(s)" + created + skipped);
        return "redirect:/admin/prompts";
    }

    @PostMapping("/prompts")
    public String createPrompt(@RequestParam String name, @RequestParam LlmStage stage,
            @RequestParam(defaultValue = "false") boolean isDefault, @RequestParam String body,
            RedirectAttributes flash) {
        prompts.create(name, stage, isDefault, body);
        flash.addFlashAttribute(MESSAGE, "Prompt " + name + " created");
        return "redirect:/admin/prompts/" + name;
    }

    /** One prompt: its versions, newest first, with the content of the latest or of version {@code v}. */
    @GetMapping("/prompts/{name}")
    public String prompt(@PathVariable String name, @RequestParam(required = false) @Nullable Integer v,
            Model model) {
        List<PromptVersion> versions = prompts.versions(name).reversed();
        model.addAttribute("name", name);
        model.addAttribute("versions", versions);
        model.addAttribute("selected", v != null ? prompts.version(name, v)
                : versions.isEmpty() ? null : versions.get(0));
        model.addAttribute("categories", prompts.export().stream().filter(b -> b.name().equals(name))
                .flatMap(b -> b.categories().stream()).toList());
        return "admin/prompt";
    }

    @PostMapping("/prompts/{name}/versions")
    public String addVersion(@PathVariable String name, @RequestParam String body, RedirectAttributes flash) {
        prompts.addVersion(name, body);
        flash.addFlashAttribute(MESSAGE, "New version saved");
        return "redirect:/admin/prompts/" + name;
    }

    @PostMapping("/prompts/{name}/default")
    public String makeDefault(@PathVariable String name, RedirectAttributes flash) {
        prompts.makeDefault(name);
        flash.addFlashAttribute(MESSAGE, name + " is now the default");
        return "redirect:/admin/prompts";
    }

    // ---- categories ----

    /** The tree: the roots, or one category with its path, settings, edit forms and children. */
    @GetMapping("/categories")
    public String categories(@RequestParam(required = false) @Nullable String id,
            @RequestParam(required = false) @Nullable String q, Model model) {
        CategoryId categoryId = id == null || id.isBlank() ? null : CategoryId.of(id.strip());
        if (categoryId != null) {
            model.addAttribute("category", categories.category(categoryId));
            model.addAttribute("ancestors", categories.ancestors(categoryId));
            model.addAttribute("effective", prompts.effective(categoryId));
            model.addAttribute("variantKeys", categories.variantKeys(categoryId));
        }
        if (q != null && !q.isBlank()) {
            model.addAttribute("q", q.strip());
            model.addAttribute("results", categories.search(q, SEARCH_LIMIT));
        }
        model.addAttribute("children", categories.children(categoryId));
        model.addAttribute("prompts", prompts.prompts().stream().filter(p -> p.stage() == LlmStage.DESCRIPTION)
                .toList());
        return "admin/categories";
    }

    @PostMapping("/categories/add")
    public String addCategory(@RequestParam(required = false) @Nullable String parent, @RequestParam String id,
            @RequestParam String name, @RequestParam(defaultValue = "false") boolean leaf, RedirectAttributes flash) {
        CategoryId parentId = parent == null || parent.isBlank() ? null : CategoryId.of(parent);
        Category created = categories.create(CategoryId.of(id.strip()), parentId, name, leaf);
        flash.addFlashAttribute(MESSAGE, "Category " + created.id().value() + " added");
        return parentId == null ? "redirect:/admin/categories" : "redirect:/admin/categories?id=" + parentId.value();
    }

    @PostMapping("/categories/{id}/edit")
    public String editCategory(@PathVariable String id, @RequestParam String name,
            @RequestParam(defaultValue = "false") boolean leaf, RedirectAttributes flash) {
        categories.update(CategoryId.of(id), name, leaf);
        flash.addFlashAttribute(MESSAGE, "Category saved");
        return "redirect:/admin/categories?id=" + id;
    }

    @PostMapping("/categories/{id}/retire")
    public String retireCategory(@PathVariable String id, RedirectAttributes flash) {
        categories.retire(CategoryId.of(id));
        flash.addFlashAttribute(MESSAGE, "Category and everything below it retired");
        return "redirect:/admin/categories?id=" + id;
    }

    @PostMapping("/categories/{id}/restore")
    public String restoreCategory(@PathVariable String id, RedirectAttributes flash) {
        categories.restore(CategoryId.of(id));
        flash.addFlashAttribute(MESSAGE, "Category restored");
        return "redirect:/admin/categories?id=" + id;
    }

    @PostMapping("/categories/import")
    public String importDump(@RequestParam("file") MultipartFile file, RedirectAttributes flash) {
        try (InputStream in = file.getInputStream()) {
            var ticket = categories.submitImport(in);
            flash.addFlashAttribute(MESSAGE, "Import queued as job " + ticket.jobId());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return "redirect:/admin/categories";
    }

    @PostMapping("/categories/{id}/prompt")
    public String assignPrompt(@PathVariable String id, @RequestParam String prompt, RedirectAttributes flash) {
        if (prompt.isBlank()) {
            prompts.unassign(CategoryId.of(id));
        } else {
            prompts.assign(CategoryId.of(id), prompt);
        }
        flash.addFlashAttribute(MESSAGE, "Prompt assignment saved");
        return "redirect:/admin/categories?id=" + id;
    }

    @PostMapping("/categories/{id}/variant-keys")
    public String variantKeys(@PathVariable String id, @RequestParam String keys, RedirectAttributes flash) {
        if (keys.isBlank()) {
            categories.clearVariantKeys(CategoryId.of(id));
        } else {
            categories.setVariantKeys(CategoryId.of(id), new HashSet<>(Arrays.asList(keys.split("[,\\s]+"))));
        }
        flash.addFlashAttribute(MESSAGE, "Variant keys saved");
        return "redirect:/admin/categories?id=" + id;
    }

    // ---- products ----

    @GetMapping("/products")
    public String products(@RequestParam(required = false) @Nullable String externalId) {
        return externalId == null || externalId.isBlank() ? "admin/product-search"
                : "redirect:/admin/products/" + externalId.strip();
    }

    /**
     * A product: one structured-data version (the latest unless {@code sd} names one) and one
     * description version (the latest unless {@code d} names one), each with its version list.
     */
    @GetMapping("/products/{externalId}")
    public String product(@PathVariable String externalId, @RequestParam(required = false) @Nullable Integer sd,
            @RequestParam(required = false) @Nullable Integer d, Model model) {
        ExternalId id = ExternalId.of(externalId);
        List<StructuredDataSummary> dataVersions = structured.versions(id);
        StructuredData data = sd == null ? structured.latest(id) : structured.version(id, sd);
        model.addAttribute("data", data);
        // extraction, image reading and category choice, shown with or without a description
        Map<LlmStage, String> dataModels = new EnumMap<>(LlmStage.class);
        dataModels.putAll(data.models());
        model.addAttribute("dataModels", dataModels);
        model.addAttribute("latestVersion", dataVersions.get(0).version());
        model.addAttribute("dataVersions", dataVersions);
        // image ids are per version: an older version gets the stored URLs matched by image content
        model.addAttribute("gallery", structured.galleryUrls(data));
        List<DescriptionSummary> descriptionVersions = descriptions.versions(id);
        model.addAttribute("descriptionVersions", descriptionVersions);
        model.addAttribute("description", null);
        if (!descriptionVersions.isEmpty()) {
            DescriptionView view = d == null ? descriptions.latest(id) : descriptions.version(id, d);
            model.addAttribute("description", view);
            StructuredData described = structured.version(id, view.description().structuredDataVersion());
            model.addAttribute("preview", renderer.render(view.description().sections(),
                    view.description().language(), displayUrls(described, view.galleryUrls())));
            model.addAttribute("stageModels", stageModels(described, view.description()));
        }
        return "admin/product";
    }

    @PostMapping("/products/{externalId}/images/{imageId}/gallery-url")
    public String galleryUrl(@PathVariable String externalId, @PathVariable String imageId, @RequestParam String url,
            RedirectAttributes flash) {
        structured.setGalleryUrl(ExternalId.of(externalId), imageId, url);
        flash.addFlashAttribute(MESSAGE, "Gallery URL saved");
        return "redirect:/admin/products/" + externalId;
    }

    @PostMapping("/products/{externalId}/category")
    public String category(@PathVariable String externalId, @RequestParam String categoryId,
            RedirectAttributes flash) {
        structured.setCategory(ExternalId.of(externalId), CategoryId.of(categoryId.strip()));
        flash.addFlashAttribute(MESSAGE, "Category set; a new structured-data version was created");
        return "redirect:/admin/products/" + externalId;
    }

    static Map<String, URI> displayUrls(StructuredData data, Map<String, String> gallery) {
        Map<String, URI> out = new java.util.LinkedHashMap<>();
        for (ProductImage image : data.images()) {
            String url = gallery.get(image.id());
            if (url != null) {
                out.put(image.id(), URI.create(url));
            } else if (!image.sourceUrls().isEmpty()) {
                out.put(image.id(), image.sourceUrls().get(0));
            }
        }
        return out;
    }

    /**
     * Model per stage behind a description, in pipeline order: extraction, image reading and
     * category choice from the structured data it describes, then writing and polishing.
     */
    static Map<LlmStage, String> stageModels(StructuredData described, Description description) {
        Map<LlmStage, String> out = new EnumMap<>(LlmStage.class);
        out.putAll(described.models());
        out.putAll(description.generation().models());
        return out;
    }

    // ---- templates ----

    @GetMapping("/templates")
    public String templates(@RequestParam(defaultValue = "0") int page, Model model) {
        int current = Math.max(0, page);
        List<CollectionTemplate> list = templates.templates(PAGE_SIZE + 1, current * PAGE_SIZE);
        model.addAttribute("templates", list.subList(0, Math.min(list.size(), PAGE_SIZE)));
        model.addAttribute("page", current);
        model.addAttribute("hasNext", list.size() > PAGE_SIZE);
        return "admin/templates";
    }

    @GetMapping("/templates/{id}")
    public String template(@PathVariable UUID id, Model model) {
        CollectionTemplate template = templates.template(id);
        model.addAttribute("template", template);
        // images belong to the product the template came from, so the preview shows their ids only
        model.addAttribute("preview", renderer.render(template.sections(), TEMPLATE_LANGUAGE, Map.of()));
        return "admin/template";
    }

    @PostMapping("/templates/{id}/retire")
    public String retireTemplate(@PathVariable UUID id, RedirectAttributes flash) {
        templates.retire(id);
        flash.addFlashAttribute(MESSAGE, "Template retired; the next description of its collection writes a new one");
        return "redirect:/admin/templates/" + id;
    }

    // ---- jobs ----

    @GetMapping("/jobs")
    public String jobs(Model model) {
        model.addAttribute("jobs", jobs.recent(200));
        return "admin/jobs";
    }

    @ExceptionHandler(DomainException.class)
    public String domainError(DomainException e, Model model) {
        model.addAttribute(ERROR, e.code() + ": " + e.getMessage());
        return "admin/error";
    }
}
