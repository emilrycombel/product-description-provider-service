package pl.descgen.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.in.PromptAdministration;

/** Prompts: versions, defaults, and moving every prompt between installations as one file. */
@RestController
@RequestMapping(Responses.API)
public class PromptController {

    private final PromptAdministration prompts;

    public PromptController(PromptAdministration prompts) {
        this.prompts = prompts;
    }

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
}
