package pl.descgen.rest;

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

    @GetMapping("/jobs/{jobId}")
    public Map<String, @Nullable Object> job(@PathVariable UUID jobId) {
        return Responses.job(jobs.get(jobId));
    }

    @GetMapping("/jobs")
    public List<Map<String, @Nullable Object>> recentJobs(@RequestParam(defaultValue = "50") int limit) {
        return jobs.recent(limit).stream().map(Responses::job).toList();
    }

    // ---- LLM endpoints, models, defaults ----

    @GetMapping("/llm-endpoints")
    public List<Map<String, @Nullable Object>> endpoints() {
        return llm.endpoints().stream().map(Responses::endpoint).toList();
    }

    @GetMapping("/llm-endpoints/{name}")
    public Map<String, @Nullable Object> endpoint(@PathVariable String name) {
        return Responses.endpoint(llm.endpoint(name));
    }

    @PutMapping(path = "/llm-endpoints/{name}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, @Nullable Object> saveEndpoint(@PathVariable String name,
            @RequestBody Dtos.EndpointRequest request) {
        return Responses.endpoint(llm.saveEndpoint(request.toDomain(name, storedKey(name))));
    }

    private @Nullable ApiKey storedKey(String name) {
        return llm.endpoints().stream().filter(e -> e.name().equals(name)).findFirst()
                .map(LlmEndpoint::apiKey).orElse(null);
    }

    @DeleteMapping("/llm-endpoints/{name}")
    public ResponseEntity<Void> deleteEndpoint(@PathVariable String name) {
        llm.deleteEndpoint(name);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/llm-endpoints/{name}/remote-models")
    public List<String> remoteModels(@PathVariable String name) {
        return llm.remoteModels(name);
    }

    @GetMapping("/llm-models")
    public List<Map<String, @Nullable Object>> models() {
        return llm.models().stream().map(Responses::model).toList();
    }

    @GetMapping("/llm-models/{name}")
    public Map<String, @Nullable Object> model(@PathVariable String name) {
        return Responses.model(llm.model(name));
    }

    @PutMapping(path = "/llm-models/{name}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, @Nullable Object> saveModel(@PathVariable String name, @RequestBody Dtos.ModelRequest request) {
        return Responses.model(llm.saveModel(request.toDomain(name)));
    }

    @DeleteMapping("/llm-models/{name}")
    public ResponseEntity<Void> deleteModel(@PathVariable String name) {
        llm.deleteModel(name);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/llm-models/{name}:test")
    public ProbeResult probe(@PathVariable String name) {
        return llm.probe(name);
    }

    @GetMapping("/llm-defaults")
    public Map<LlmStage, String> defaults() {
        Map<LlmStage, String> out = new EnumMap<>(LlmStage.class);
        out.putAll(llm.stageDefaults());
        return out;
    }

    @PutMapping(path = "/llm-defaults/{stage}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<LlmStage, String> setDefault(@PathVariable String stage, @RequestBody Dtos.StageDefaultRequest request) {
        llm.setStageDefault(Dtos.parseEnum(LlmStage.class, stage, "stage"), request.model());
        return defaults();
    }

    @DeleteMapping("/llm-defaults/{stage}")
    public ResponseEntity<Void> clearDefault(@PathVariable String stage) {
        llm.clearStageDefault(Dtos.parseEnum(LlmStage.class, stage, "stage"));
        return ResponseEntity.noContent().build();
    }

    // ---- prompts ----

    @GetMapping("/prompts")
    public List<Map<String, @Nullable Object>> prompts() {
        return prompts.prompts().stream().map(Responses::prompt).toList();
    }

    @PostMapping(path = "/prompts", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> createPrompt(@RequestBody Dtos.PromptCreateRequest request) {
        var version = prompts.create(request.name(), Dtos.parseEnum(LlmStage.class, request.stage(), "stage"),
                Boolean.TRUE.equals(request.isDefault()), request.body());
        return ResponseEntity.status(201).body(Responses.promptVersion(version));
    }

    @GetMapping("/prompts/{name}/versions")
    public List<Map<String, @Nullable Object>> promptVersions(@PathVariable String name) {
        return prompts.versions(name).stream().map(Responses::promptVersion).toList();
    }

    @GetMapping("/prompts/{name}/versions/{version}")
    public Map<String, @Nullable Object> promptVersion(@PathVariable String name, @PathVariable int version) {
        return Responses.promptVersion(prompts.version(name, version));
    }

    @PostMapping(path = "/prompts/{name}/versions", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> addPromptVersion(@PathVariable String name,
            @RequestBody Dtos.PromptVersionRequest request) {
        return ResponseEntity.status(201).body(Responses.promptVersion(prompts.addVersion(name, request.body())));
    }

    @PostMapping("/prompts/{name}:make-default")
    public ResponseEntity<Void> makeDefault(@PathVariable String name) {
        prompts.makeDefault(name);
        return ResponseEntity.noContent().build();
    }

    // ---- categories ----

    @PostMapping(path = "/categories:import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> importMultipart(@RequestParam("file") MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return ProductController.accepted(categories.submitImport(in));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @PostMapping(path = "/categories:import", consumes = {MediaType.APPLICATION_JSON_VALUE,
        "application/x-ndjson", MediaType.APPLICATION_OCTET_STREAM_VALUE})
    public ResponseEntity<Map<String, @Nullable Object>> importBody(InputStream body) {
        return ProductController.accepted(categories.submitImport(body));
    }

    @GetMapping("/categories/{id}")
    public Map<String, @Nullable Object> category(@PathVariable String id) {
        return Responses.category(categories.category(CategoryId.of(id)));
    }

    @PutMapping(path = "/categories/{id}/prompt", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, @Nullable Object> assignPrompt(@PathVariable String id,
            @RequestBody Dtos.AssignPromptRequest request) {
        prompts.assign(CategoryId.of(id), request.prompt());
        return Responses.effectivePrompt(prompts.effective(CategoryId.of(id)));
    }

    @DeleteMapping("/categories/{id}/prompt")
    public ResponseEntity<Void> unassignPrompt(@PathVariable String id) {
        prompts.unassign(CategoryId.of(id));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/categories/{id}/effective-prompt")
    public Map<String, @Nullable Object> effectivePrompt(@PathVariable String id) {
        return Responses.effectivePrompt(prompts.effective(CategoryId.of(id)));
    }

    @GetMapping("/categories/{id}/variant-keys")
    public CategoryAdministration.VariantKeysView variantKeys(@PathVariable String id) {
        return categories.variantKeys(CategoryId.of(id));
    }

    @PutMapping(path = "/categories/{id}/variant-keys", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CategoryAdministration.VariantKeysView setVariantKeys(@PathVariable String id,
            @RequestBody Dtos.VariantKeysRequest request) {
        categories.setVariantKeys(CategoryId.of(id), new HashSet<>(request.keys()));
        return categories.variantKeys(CategoryId.of(id));
    }

    @DeleteMapping("/categories/{id}/variant-keys")
    public ResponseEntity<Void> clearVariantKeys(@PathVariable String id) {
        categories.clearVariantKeys(CategoryId.of(id));
        return ResponseEntity.noContent().build();
    }

    // ---- templates ----

    @GetMapping("/templates")
    public List<Map<String, @Nullable Object>> templates(@RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return templates.templates(limit, offset).stream().map(Responses::template).toList();
    }

    @GetMapping("/templates/{id}")
    public Map<String, @Nullable Object> template(@PathVariable UUID id) {
        return Responses.template(templates.template(id));
    }

    @PostMapping("/templates/{id}:retire")
    public Map<String, @Nullable Object> retire(@PathVariable UUID id) {
        return Responses.template(templates.retire(id));
    }
}
