package pl.descgen.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ProbeResult;
import pl.descgen.core.port.in.CategoryAdministration;
import pl.descgen.core.port.in.JobQueries;
import pl.descgen.core.port.in.LlmAdministration;
import pl.descgen.core.port.in.PromptAdministration;
import pl.descgen.core.port.in.TemplateAdministration;

/** Jobs, LLM configuration, prompts, categories and templates. */
@RestController
@RequestMapping(Responses.API)
public class AdminController {

    private final JobQueries jobs;
    private final LlmAdministration llm;
    private final PromptAdministration prompts;
    private final CategoryAdministration categories;
    private final TemplateAdministration templates;

    public AdminController(JobQueries jobs, LlmAdministration llm, PromptAdministration prompts,
            CategoryAdministration categories, TemplateAdministration templates) {
        this.jobs = jobs;
        this.llm = llm;
        this.prompts = prompts;
        this.categories = categories;
        this.templates = templates;
    }

    // ---- jobs ----

    @Operation(
            tags = OpenApiDocumentation.TAG_JOBS,
            summary = "Job status",
            description = "QUEUED, RUNNING, SUCCEEDED (follow _links.result) or FAILED (see error). Transient failures "
                    + "are retried with backoff before a job fails.")
    @ApiResponses(
            @ApiResponse(
                    responseCode = "200",
                    description = "OK",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = ApiExamples.JOB))))
    @GetMapping("/jobs/{jobId}")
    public Map<String, @Nullable Object> job(@PathVariable UUID jobId) {
        return Responses.job(jobs.get(jobId));
    }

    @Operation(tags = OpenApiDocumentation.TAG_JOBS, summary = "Recent jobs", description = "Newest first.")
    @GetMapping("/jobs")
    public List<Map<String, @Nullable Object>> recentJobs(@RequestParam(defaultValue = "50") int limit) {
        return jobs.recent(limit).stream().map(Responses::job).toList();
    }

    // ---- LLM endpoints, models, defaults ----

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "List LLM endpoints",
            description = "API keys are never returned; hasApiKey says whether one is stored.")
    @GetMapping("/llm-endpoints")
    public List<Map<String, @Nullable Object>> endpoints() {
        return llm.endpoints().stream().map(Responses::endpoint).toList();
    }

    @Operation(tags = OpenApiDocumentation.TAG_LLM, summary = "One LLM endpoint")
    @GetMapping("/llm-endpoints/{name}")
    public Map<String, @Nullable Object> endpoint(@PathVariable String name) {
        return Responses.endpoint(llm.endpoint(name));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Create or update an LLM endpoint",
            description = "Any OpenAI-compatible server: OpenAI, LiteLLM, LM Studio, llama.cpp. One endpoint can serve "
                    + "many models.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(
                    mediaType = "application/json",
                    examples = @ExampleObject(value = ApiExamples.ENDPOINT_REQUEST)))
    @PutMapping(path = "/llm-endpoints/{name}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, @Nullable Object> saveEndpoint(@PathVariable String name,
            @RequestBody Dtos.EndpointRequest request) {
        return Responses.endpoint(llm.saveEndpoint(request.toDomain(name, storedKey(name))));
    }

    private @Nullable ApiKey storedKey(String name) {
        return llm.endpoints().stream().filter(e -> e.name().equals(name)).findFirst()
                .map(LlmEndpoint::apiKey).orElse(null);
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Delete an LLM endpoint",
            description = "Refused while models use it.")
    @ApiResponses(@ApiResponse(responseCode = "204", description = "Deleted"))
    @DeleteMapping("/llm-endpoints/{name}")
    public ResponseEntity<Void> deleteEndpoint(@PathVariable String name) {
        llm.deleteEndpoint(name);
        return ResponseEntity.noContent().build();
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Models offered by the server",
            description = "Calls the server's /v1/models.")
    @GetMapping("/llm-endpoints/{name}/remote-models")
    public List<String> remoteModels(@PathVariable String name) {
        return llm.remoteModels(name);
    }

    @Operation(tags = OpenApiDocumentation.TAG_LLM, summary = "List models")
    @GetMapping("/llm-models")
    public List<Map<String, @Nullable Object>> models() {
        return llm.models().stream().map(Responses::model).toList();
    }

    @Operation(tags = OpenApiDocumentation.TAG_LLM, summary = "One model")
    @GetMapping("/llm-models/{name}")
    public Map<String, @Nullable Object> model(@PathVariable String name) {
        return Responses.model(llm.model(name));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Create or update a model",
            description = "A save that would remove a capability needed by a stage the model is the default for is "
                    + "refused.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(
                    mediaType = "application/json",
                    examples = @ExampleObject(value = ApiExamples.MODEL_REQUEST)))
    @PutMapping(path = "/llm-models/{name}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, @Nullable Object> saveModel(@PathVariable String name, @RequestBody Dtos.ModelRequest request) {
        return Responses.model(llm.saveModel(request.toDomain(name)));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Delete a model",
            description = "Refused while it is a stage default.")
    @ApiResponses(@ApiResponse(responseCode = "204", description = "Deleted"))
    @DeleteMapping("/llm-models/{name}")
    public ResponseEntity<Void> deleteModel(@PathVariable String name) {
        llm.deleteModel(name);
        return ResponseEntity.noContent().build();
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Test a model",
            description = "Sends small requests to check that the server answers and which of JSON mode, JSON schema "
                    + "and vision actually work.")
    @PostMapping("/llm-models/{name}:test")
    public ProbeResult probe(@PathVariable String name) {
        return llm.probe(name);
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Default model per stage",
            description = "Stages: EXTRACTION, VISION, CATEGORY, DESCRIPTION, POLISH. VISION and CATEGORY fall back to "
                    + "EXTRACTION.")
    @GetMapping("/llm-defaults")
    public Map<LlmStage, String> defaults() {
        Map<LlmStage, String> out = new EnumMap<>(LlmStage.class);
        out.putAll(llm.stageDefaults());
        return out;
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Export the models configuration",
            description = "Endpoints, models and stage defaults as one JSON file, in the shape the PUT endpoints "
                    + "take. API keys and extra header values are never exported: endpoints show only whether "
                    + "a key is set and the header names.")
    @GetMapping(path = "/llm-config:export", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> exportLlmConfig() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"models-config.json\"")
                .body(Responses.llmConfiguration(llm.endpoints(), llm.models(), llm.stageDefaults()));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Set a stage default",
            description = "The model must have the capabilities the stage needs.")
    @PutMapping(path = "/llm-defaults/{stage}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<LlmStage, String> setDefault(@PathVariable String stage, @RequestBody Dtos.StageDefaultRequest request) {
        llm.setStageDefault(Dtos.parseEnum(LlmStage.class, stage, "stage"), request.model());
        return defaults();
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Set several stage defaults at once",
            description = "Stage name to model name; null clears the stage, and stages left out keep their "
                    + "default. Every model is checked first, so one bad choice changes nothing.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    examples = @ExampleObject(value = ApiExamples.STAGE_DEFAULTS)))
    @PutMapping(path = "/llm-defaults", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<LlmStage, String> setDefaults(@RequestBody Map<String, @Nullable String> request) {
        Map<LlmStage, Optional<String>> changes = new EnumMap<>(LlmStage.class);
        request.forEach((stage, model) -> changes.put(Dtos.parseEnum(LlmStage.class, stage, "stage"),
                model == null || model.isBlank() ? Optional.empty() : Optional.of(model)));
        llm.setStageDefaults(changes);
        return defaults();
    }

    @Operation(tags = OpenApiDocumentation.TAG_LLM, summary = "Clear a stage default")
    @ApiResponses(@ApiResponse(responseCode = "204", description = "Cleared"))
    @DeleteMapping("/llm-defaults/{stage}")
    public ResponseEntity<Void> clearDefault(@PathVariable String stage) {
        llm.clearStageDefault(Dtos.parseEnum(LlmStage.class, stage, "stage"));
        return ResponseEntity.noContent().build();
    }

    // ---- prompts ----

    @Operation(
            tags = OpenApiDocumentation.TAG_PROMPTS,
            summary = "Export every prompt",
            description = "A JSON file with every prompt, all its versions (oldest first) and the categories it is "
                    + "assigned to; `POST /prompts:import` reads it.")
    @GetMapping(path = "/prompts:export", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> exportPrompts() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        prompts.exportTo(out);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"prompts.json\"")
                .body(out.toByteArray());
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_PROMPTS,
            summary = "Import prompts (file upload)",
            description = "Multipart field file: a file from `GET /prompts:export`. Adds missing prompts, versions "
                    + "whose text a prompt does not have (the file's current text becomes the newest version), "
                    + "defaults and category assignments. Nothing is deleted, and a file that could only be "
                    + "imported in part is refused before anything is written.")
    @PostMapping(path = "/prompts:import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, @Nullable Object> importPromptsFile(@RequestParam("file") MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return Responses.promptImport(prompts.importFrom(in));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_PROMPTS,
            summary = "Import prompts (request body)",
            description = "Same as the file upload, with the file as the request body.")
    @PostMapping(path = "/prompts:import", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, @Nullable Object> importPromptsBody(InputStream body) {
        return Responses.promptImport(prompts.importFrom(body));
    }

    @Operation(tags = OpenApiDocumentation.TAG_PROMPTS, summary = "List prompts")
    @GetMapping("/prompts")
    public List<Map<String, @Nullable Object>> prompts() {
        return prompts.prompts().stream().map(Responses::prompt).toList();
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_PROMPTS,
            summary = "Create a prompt",
            description = "With its first version. The output contract is appended by the service, so a prompt cannot "
                    + "break parsing.")
    @PostMapping(path = "/prompts", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> createPrompt(@RequestBody Dtos.PromptCreateRequest request) {
        var version = prompts.create(request.name(), Dtos.parseEnum(LlmStage.class, request.stage(), "stage"),
                Boolean.TRUE.equals(request.isDefault()), request.body());
        return ResponseEntity.status(201).body(Responses.promptVersion(version));
    }

    @Operation(tags = OpenApiDocumentation.TAG_PROMPTS, summary = "Versions of a prompt")
    @GetMapping("/prompts/{name}/versions")
    public List<Map<String, @Nullable Object>> promptVersions(@PathVariable String name) {
        return prompts.versions(name).stream().map(Responses::promptVersion).toList();
    }

    @Operation(tags = OpenApiDocumentation.TAG_PROMPTS, summary = "One prompt version")
    @GetMapping("/prompts/{name}/versions/{version}")
    public Map<String, @Nullable Object> promptVersion(@PathVariable String name, @PathVariable int version) {
        return Responses.promptVersion(prompts.version(name, version));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_PROMPTS,
            summary = "Add a prompt version",
            description = "New descriptions use it; existing descriptions keep the version they were written with.")
    @PostMapping(path = "/prompts/{name}/versions", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> addPromptVersion(@PathVariable String name,
            @RequestBody Dtos.PromptVersionRequest request) {
        return ResponseEntity.status(201).body(Responses.promptVersion(prompts.addVersion(name, request.body())));
    }

    @Operation(tags = OpenApiDocumentation.TAG_PROMPTS, summary = "Make a prompt the stage default")
    @ApiResponses(@ApiResponse(responseCode = "204", description = "Done"))
    @PostMapping("/prompts/{name}:make-default")
    public ResponseEntity<Void> makeDefault(@PathVariable String name) {
        prompts.makeDefault(name);
        return ResponseEntity.noContent().build();
    }

    // ---- categories ----

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "Import the Allegro category tree (file upload)",
            description = "Multipart field file: a JSON array, a {\"categories\": [...]} object or NDJSON, each entry "
                    + "with id, name and parent.id or parentId. Categories missing from the dump are retired.")
    @ApiResponses(
            @ApiResponse(
                    responseCode = "202",
                    description = "Job accepted (or the identical active job reused). Poll the job in Location.",
                    headers = @Header(name = "Location", description = "URL of the job"),
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = ApiExamples.TICKET))))
    @PostMapping(path = "/categories:import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> importMultipart(@RequestParam("file") MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return ProductController.accepted(categories.submitImport(in));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "Import the Allegro category tree (request body)",
            description = "Same formats as the file upload, sent as the request body.")
    @ApiResponses(
            @ApiResponse(
                    responseCode = "202",
                    description = "Job accepted (or the identical active job reused). Poll the job in Location.",
                    headers = @Header(name = "Location", description = "URL of the job"),
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = ApiExamples.TICKET))))
    @PostMapping(path = "/categories:import", consumes = {MediaType.APPLICATION_JSON_VALUE,
        "application/x-ndjson", MediaType.APPLICATION_OCTET_STREAM_VALUE})
    public ResponseEntity<Map<String, @Nullable Object>> importBody(InputStream body) {
        return ProductController.accepted(categories.submitImport(body));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "Browse or search categories",
            description = "With `q`: categories whose id equals it or whose name contains it (at most `limit`). "
                    + "Otherwise the children of `parent`, or the roots without it, each with its own number of "
                    + "children. Retired categories are included and marked.")
    @GetMapping("/categories")
    public List<Map<String, @Nullable Object>> categories(@RequestParam(required = false) @Nullable String parent,
            @RequestParam(required = false) @Nullable String q, @RequestParam(defaultValue = "50") int limit) {
        if (q != null && !q.isBlank()) {
            return categories.search(q, limit).stream().map(Responses::category).toList();
        }
        CategoryId parentId = parent == null || parent.isBlank() ? null : CategoryId.of(parent);
        return categories.children(parentId).stream().map(Responses::categoryNode).toList();
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "Export the category tree",
            description = "Every category, retired ones included, in the import format: a JSON array of id, name, "
                    + "parent.id and leaf, plus retired. Import it again to keep manual edits, since an import "
                    + "makes the tree match the dump.")
    @GetMapping(path = "/categories:export", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<Map<String, @Nullable Object>>> export() {
        List<Map<String, @Nullable Object>> out = new ArrayList<>();
        for (Category c : categories.export()) {
            Map<String, @Nullable Object> m = new LinkedHashMap<>();
            m.put("id", c.id().value());
            m.put("name", c.name());
            m.put("parent", c.parentId() == null ? null : Map.of("id", c.parentId().value()));
            m.put("leaf", c.leaf());
            m.put("retired", c.retired());
            out.add(m);
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"categories.json\"")
                .body(out);
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "Add a category",
            description = "Manual edits last until the next import, which makes the tree match the dump; export "
                    + "the tree to keep them. A leaf parent stops being a leaf.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    examples = @ExampleObject(value = ApiExamples.CATEGORY_CREATE)))
    @ApiResponses(@ApiResponse(responseCode = "201", description = "Created"))
    @PostMapping(path = "/categories", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> createCategory(
            @RequestBody Dtos.CategoryCreateRequest request) {
        String parent = request.parentId();
        Category created = categories.create(CategoryId.of(request.id()),
                parent == null || parent.isBlank() ? null : CategoryId.of(parent), request.name(),
                !Boolean.FALSE.equals(request.leaf()));
        URI location = URI.create(Responses.API + "/categories/" + Responses.encode(created.id().value()));
        return ResponseEntity.created(location).body(Responses.category(created));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "Rename a category or change its leaf flag",
            description = "A rename updates the paths of every category below it. A category with active "
                    + "subcategories cannot be a leaf.")
    @PatchMapping(path = "/categories/{id}", consumes = {MediaType.APPLICATION_JSON_VALUE,
        "application/merge-patch+json"})
    public Map<String, @Nullable Object> updateCategory(@PathVariable String id,
            @RequestBody Dtos.CategoryUpdateRequest request) {
        Category current = categories.category(CategoryId.of(id));
        String name = request.name();
        Boolean leaf = request.leaf();
        return Responses.category(categories.update(current.id(), name == null ? current.name() : name,
                leaf == null ? current.leaf() : leaf));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "Retire a category and everything below it",
            description = "Retired categories are no longer assignable; products already using them keep them.")
    @PostMapping("/categories/{id}:retire")
    public Map<String, @Nullable Object> retireCategory(@PathVariable String id) {
        return Responses.category(categories.retire(CategoryId.of(id)));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "Restore a retired category",
            description = "Only this category; its parent must be active.")
    @PostMapping("/categories/{id}:restore")
    public Map<String, @Nullable Object> restoreCategory(@PathVariable String id) {
        return Responses.category(categories.restore(CategoryId.of(id)));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "One category",
            description = "With its path from the root.")
    @GetMapping("/categories/{id}")
    public Map<String, @Nullable Object> category(@PathVariable String id) {
        return Responses.category(categories.category(CategoryId.of(id)));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "Assign a description prompt to a category",
            description = "Subcategories inherit it; the nearest assigned ancestor wins, otherwise the default prompt "
                    + "applies.")
    @PutMapping(path = "/categories/{id}/prompt", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, @Nullable Object> assignPrompt(@PathVariable String id,
            @RequestBody Dtos.AssignPromptRequest request) {
        prompts.assign(CategoryId.of(id), request.prompt());
        return Responses.effectivePrompt(prompts.effective(CategoryId.of(id)));
    }

    @Operation(tags = OpenApiDocumentation.TAG_CATEGORIES, summary = "Remove a category's prompt")
    @ApiResponses(@ApiResponse(responseCode = "204", description = "Removed"))
    @DeleteMapping("/categories/{id}/prompt")
    public ResponseEntity<Void> unassignPrompt(@PathVariable String id) {
        prompts.unassign(CategoryId.of(id));
        return ResponseEntity.noContent().build();
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "Prompt that applies to a category",
            description = "And the category it is inherited from.")
    @GetMapping("/categories/{id}/effective-prompt")
    public Map<String, @Nullable Object> effectivePrompt(@PathVariable String id) {
        return Responses.effectivePrompt(prompts.effective(CategoryId.of(id)));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_CATEGORIES,
            summary = "Variant keys of a category",
            description = "Fact keys that may differ between products sharing a collection template; defaults apply "
                    + "when none are set.")
    @GetMapping("/categories/{id}/variant-keys")
    public CategoryAdministration.VariantKeysView variantKeys(@PathVariable String id) {
        return categories.variantKeys(CategoryId.of(id));
    }

    @Operation(tags = OpenApiDocumentation.TAG_CATEGORIES, summary = "Set variant keys")
    @PutMapping(path = "/categories/{id}/variant-keys", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CategoryAdministration.VariantKeysView setVariantKeys(@PathVariable String id,
            @RequestBody Dtos.VariantKeysRequest request) {
        categories.setVariantKeys(CategoryId.of(id), new HashSet<>(request.keys()));
        return categories.variantKeys(CategoryId.of(id));
    }

    @Operation(tags = OpenApiDocumentation.TAG_CATEGORIES, summary = "Reset variant keys to the defaults")
    @ApiResponses(@ApiResponse(responseCode = "204", description = "Reset"))
    @DeleteMapping("/categories/{id}/variant-keys")
    public ResponseEntity<Void> clearVariantKeys(@PathVariable String id) {
        categories.clearVariantKeys(CategoryId.of(id));
        return ResponseEntity.noContent().build();
    }

    // ---- templates ----

    @Operation(tags = OpenApiDocumentation.TAG_TEMPLATES, summary = "List collection templates")
    @GetMapping("/templates")
    public List<Map<String, @Nullable Object>> templates(@RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return templates.templates(limit, offset).stream().map(Responses::template).toList();
    }

    @Operation(tags = OpenApiDocumentation.TAG_TEMPLATES, summary = "One collection template")
    @GetMapping("/templates/{id}")
    public Map<String, @Nullable Object> template(@PathVariable UUID id) {
        return Responses.template(templates.template(id));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_TEMPLATES,
            summary = "Retire a template",
            description = "Siblings no longer reuse it; the next description of the collection writes a new one.")
    @PostMapping("/templates/{id}:retire")
    public Map<String, @Nullable Object> retire(@PathVariable UUID id) {
        return Responses.template(templates.retire(id));
    }
}
