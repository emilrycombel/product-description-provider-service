package pl.descgen.rest;

import io.swagger.v3.oas.annotations.Operation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pl.descgen.core.port.in.LlmAdministration;

/** Moving the models configuration (endpoints, models, stage defaults) between installations as one file. */
@RestController
@RequestMapping(Responses.API)
public class LlmConfigController {

    private static final String IMPORT_RULES = "Adds endpoints and models whose names are not here yet and "
            + "defaults for stages without one; what is already here is kept as it is and listed under kept. "
            + "Exports carry no secrets: a new endpoint whose provider needs an API key must have \"apiKey\" "
            + "added to it in the file, and keys or header values the file lacks are listed under "
            + "secretsToEnter. A file that could only be imported in part is refused before anything is written.";

    private final LlmAdministration llm;

    public LlmConfigController(LlmAdministration llm) {
        this.llm = llm;
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Export the models configuration",
            description = "Endpoints, models and stage defaults as one JSON file; `POST /llm-config:import` reads "
                    + "it. API keys and extra header values are never exported: endpoints show only whether a key "
                    + "is set and the header names.")
    @GetMapping(path = "/llm-config:export", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> exportLlmConfig() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        llm.exportTo(out);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"models-config.json\"")
                .body(out.toByteArray());
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Import the models configuration (file upload)",
            description = "Multipart field file: a file from `GET /llm-config:export`. " + IMPORT_RULES)
    @PostMapping(path = "/llm-config:import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, @Nullable Object> importLlmConfigFile(@RequestParam("file") MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return Responses.llmImport(llm.importFrom(in));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_LLM,
            summary = "Import the models configuration (request body)",
            description = "Same as the file upload, with the file as the request body. " + IMPORT_RULES)
    @PostMapping(path = "/llm-config:import", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, @Nullable Object> importLlmConfigBody(InputStream body) {
        return Responses.llmImport(llm.importFrom(body));
    }
}
