package pl.descgen.ui;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.DomainException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.description.HtmlRenderer;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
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

/**
 * Admin pages. Forms post and redirect (they work without JavaScript); htmx only enhances the
 * model test button. Errors from the domain come back as a flash message on the same page.
 */
@Controller
@RequestMapping("/admin")
public class AdminUiController {

    private static final String MESSAGE = "message";
    private static final String ERROR = "error";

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

    @GetMapping("/llm")
    public String llm(Model model) {
        model.addAttribute("endpoints", llm.endpoints());
        model.addAttribute("models", llm.models());
        model.addAttribute("defaults", llm.stageDefaults());
        model.addAttribute("providers", LlmProvider.values());
        model.addAttribute("stages", LlmStage.values());
        model.addAttribute("capabilities", Capability.values());
        return "admin/llm";
    }

    @PostMapping("/llm/endpoints")
    public String saveEndpoint(@RequestParam String name, @RequestParam LlmProvider provider,
            @RequestParam(required = false) @Nullable String baseUrl,
            @RequestParam(required = false) @Nullable String apiKey,
            @RequestParam(defaultValue = "120") int timeoutSeconds,
                    @RequestParam(defaultValue = "1") int maxConcurrency,
            RedirectAttributes flash) {
        String url = baseUrl == null || baseUrl.isBlank() ? provider.defaultBaseUrl().orElse("") : baseUrl.strip();
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("INVALID_INPUT", "base URL is not a valid URL: " + url, e);
        }
        // a blank key field keeps the stored key, as in the REST API
        ApiKey stored = llm.endpoints().stream().filter(e -> e.name().equals(name)).findFirst()
                .map(LlmEndpoint::apiKey).orElse(null);
        llm.saveEndpoint(new LlmEndpoint(name, provider, uri,
                apiKey == null || apiKey.isBlank() ? stored : new ApiKey(apiKey), Map.of(),
                Duration.ofSeconds(timeoutSeconds), maxConcurrency, 0));
        flash.addFlashAttribute(MESSAGE, "Endpoint " + name + " saved");
        return "redirect:/admin/llm";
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
            @RequestParam(required = false) @Nullable Capability[] capabilities, RedirectAttributes flash) {
        Set<Capability> caps = capabilities == null ? EnumSet.noneOf(Capability.class)
                : EnumSet.copyOf(Arrays.asList(capabilities));
        llm.saveModel(new LlmModel(name, endpoint, remoteModelId, new ModelParameters(temperature, maxOutputTokens, 1),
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

    @PostMapping("/llm/defaults")
    public String setDefault(@RequestParam LlmStage stage, @RequestParam String model, RedirectAttributes flash) {
        if (model.isBlank()) {
            llm.clearStageDefault(stage);
        } else {
            llm.setStageDefault(stage, model);
        }
        flash.addFlashAttribute(MESSAGE, "Default for " + stage + " updated");
        return "redirect:/admin/llm";
    }

    // ---- prompts ----

    @GetMapping("/prompts")
    public String prompts(Model model) {
        model.addAttribute("prompts", prompts.prompts());
        model.addAttribute("stages", LlmStage.values());
        return "admin/prompts";
    }

    @PostMapping("/prompts")
    public String createPrompt(@RequestParam String name, @RequestParam LlmStage stage,
            @RequestParam(defaultValue = "false") boolean isDefault, @RequestParam String body,
            RedirectAttributes flash) {
        prompts.create(name, stage, isDefault, body);
        flash.addFlashAttribute(MESSAGE, "Prompt " + name + " created");
        return "redirect:/admin/prompts/" + name;
    }

    @GetMapping("/prompts/{name}")
    public String prompt(@PathVariable String name, Model model) {
        model.addAttribute("name", name);
        model.addAttribute("versions", prompts.versions(name).reversed());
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

    @GetMapping("/categories")
    public String categories(@RequestParam(required = false) @Nullable String id, Model model) {
        if (id != null && !id.isBlank()) {
            CategoryId categoryId = CategoryId.of(id.strip());
            model.addAttribute("category", categories.category(categoryId));
            model.addAttribute("effective", prompts.effective(categoryId));
            model.addAttribute("variantKeys", categories.variantKeys(categoryId));
        }
        model.addAttribute("prompts", prompts.prompts().stream().filter(p -> p.stage() == LlmStage.DESCRIPTION)
                .toList());
        return "admin/categories";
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

    @GetMapping("/products/{externalId}")
    public String product(@PathVariable String externalId, Model model) {
        ExternalId id = ExternalId.of(externalId);
        StructuredData data = structured.latest(id);
        Map<String, String> gallery = structured.galleryUrls(id);
        model.addAttribute("data", data);
        model.addAttribute("gallery", gallery);
        try {
            DescriptionView view = descriptions.latest(id);
            model.addAttribute("description", view);
            StructuredData described = structured.version(id, view.description().structuredDataVersion());
            model.addAttribute("preview", renderer.render(view.description().sections(),
                    view.description().language(), displayUrls(described, view.galleryUrls())));
        } catch (DomainException e) {
            model.addAttribute("description", null);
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
