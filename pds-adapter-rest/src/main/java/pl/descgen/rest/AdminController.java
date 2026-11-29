package pl.descgen.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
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
            summary = "Set a stage default",
            description = "The model must have the capabilities the stage needs.")
    @PutMapping(path = "/llm-defaults/{stage}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<LlmStage, String> setDefault(@PathVariable String stage, @RequestBody Dtos.StageDefaultRequest request) {
        llm.setStageDefault(Dtos.parseEnum(LlmStage.class, stage, "stage"), request.model());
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
