package pl.descgen.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.description.AllegroDescriptionRenderer;
import pl.descgen.core.description.HtmlRenderer;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.port.in.DescriptionUseCases;
import pl.descgen.core.port.in.DescriptionView;
import pl.descgen.core.port.in.StructuredDataUseCases;
import pl.descgen.core.product.StructuredData;

/** Structured data and descriptions of one product. */
@RestController
@RequestMapping(Responses.API + "/products/{externalId}")
public class ProductController {

    private final StructuredDataUseCases structured;
    private final DescriptionUseCases descriptions;
    private final AllegroDescriptionRenderer allegro = new AllegroDescriptionRenderer();
    private final HtmlRenderer html = new HtmlRenderer();

    public ProductController(StructuredDataUseCases structured, DescriptionUseCases descriptions) {
        this.structured = structured;
        this.descriptions = descriptions;
    }

    static ResponseEntity<Map<String, @Nullable Object>> accepted(JobTicket ticket) {
        return ResponseEntity.accepted()
                .location(URI.create(Responses.API + "/jobs/" + ticket.jobId()))
                .body(Responses.ticket(ticket));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_STRUCTURED,
            summary = "Extract structured data from supplier sources",
            description = "Starts an extraction job: identifies the product, extracts facts from every text and image, "
                    + "ignores facts about other objects shown in images (e.g. the phone under a screen protector), "
                    + "deduplicates images and merges the facts. The result is a new structured-data version.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(
                    mediaType = "application/json",
                    examples = @ExampleObject(value = ApiExamples.EXTRACTION_REQUEST)))
    @ApiResponses({
            @ApiResponse(
                    responseCode = "202",
                    description = "Job accepted (or the identical active job reused). Poll the job in Location.",
                    headers = @Header(name = "Location", description = "URL of the job"),
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = ApiExamples.TICKET)))
    })
    @PutMapping(path = "/structured-data", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> extract(@PathVariable String externalId,
            @RequestBody Dtos.ExtractionRequest request) {
        return accepted(structured.submitExtraction(ExternalId.of(externalId), request.toDomain()));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_STRUCTURED,
            summary = "Latest structured data",
            description = "The newest structured-data version of the product, with facts, conflicts, images and "
                    + "warnings.")
    @ApiResponses(
            @ApiResponse(
                    responseCode = "200",
                    description = "OK",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = ApiExamples.STRUCTURED_DATA))))
    @GetMapping("/structured-data")
    public Map<String, @Nullable Object> latestStructuredData(@PathVariable String externalId) {
        ExternalId id = ExternalId.of(externalId);
        return Responses.structuredData(structured.latest(id), structured.galleryUrls(id));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_STRUCTURED,
            summary = "Structured-data version history",
            description = "Every version, newest first, with counts instead of the facts. The newest version's "
                    + "number equals the count.")
    @ApiResponses(
            @ApiResponse(
                    responseCode = "200",
                    description = "OK",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = ApiExamples.STRUCTURED_VERSIONS))))
    @GetMapping("/structured-data/versions")
    public Map<String, @Nullable Object> structuredDataVersions(@PathVariable String externalId) {
        return Responses.structuredVersions(externalId, structured.versions(ExternalId.of(externalId)));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_STRUCTURED,
            summary = "One structured-data version",
            description = "A specific, immutable version. Gallery URLs are matched to this version's images "
                    + "by content.")
    @GetMapping("/structured-data/versions/{version}")
    public Map<String, @Nullable Object> structuredDataVersion(@PathVariable String externalId,
            @PathVariable int version) {
        ExternalId id = ExternalId.of(externalId);
        // image ids are per version: an older version gets the stored URLs matched by image content
        StructuredData data = structured.version(id, version);
        return Responses.structuredData(data, structured.galleryUrls(data));
    }

    /** JSON Merge Patch of facts: a list sets values, {@code null} removes the key. */
    @Operation(
            tags = OpenApiDocumentation.TAG_STRUCTURED,
            summary = "Correct facts (JSON Merge Patch)",
            description = "A list replaces a fact's values, null removes the fact. Creates a new version; a concurrent "
                    + "correction of the same version fails with 409 and must be retried.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(
                    mediaType = "application/merge-patch+json",
                    examples = @ExampleObject(value = ApiExamples.FACT_PATCH)))
    @PatchMapping(path = "/structured-data", consumes = {"application/merge-patch+json",
        MediaType.APPLICATION_JSON_VALUE})
    public Map<String, @Nullable Object> patchFacts(@PathVariable String externalId,
            @RequestBody Map<String, @Nullable List<String>> changes) {
        Map<String, Optional<List<String>>> domain = new LinkedHashMap<>();
        changes.forEach((key, values) -> domain.put(key, Optional.ofNullable(values)));
        ExternalId id = ExternalId.of(externalId);
        return Responses.structuredData(structured.patchFacts(id, domain), structured.galleryUrls(id));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_STRUCTURED,
            summary = "Set the category",
            description = "Sets the Allegro category as a new version and remembers the choice for similar products.")
    @PutMapping(path = "/category", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, @Nullable Object> setCategory(@PathVariable String externalId,
            @RequestBody Dtos.CategoryRequest request) {
        ExternalId id = ExternalId.of(externalId);
        return Responses.structuredData(structured.setCategory(id, CategoryId.of(request.categoryId())),
                structured.galleryUrls(id));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_STRUCTURED,
            summary = "Set an image's gallery URL",
            description = "Stores the Allegro gallery URL of an image of the latest version; required before rendering "
                    + "format=allegro.")
    @ApiResponses(@ApiResponse(responseCode = "204", description = "Stored"))
    @PutMapping(path = "/images/{imageId}/gallery-url", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> setGalleryUrl(@PathVariable String externalId, @PathVariable String imageId,
            @RequestBody Dtos.GalleryUrlRequest request) {
        structured.setGalleryUrl(ExternalId.of(externalId), imageId, request.url());
        return ResponseEntity.noContent().build();
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_DESCRIPTIONS,
            summary = "Generate a description",
            description = "Starts a description job for the latest (or a chosen) structured-data version: Polish text "
                    + "and HTML with emoji, validated against Allegro's rules, optionally proof-read, and reusing a "
                    + "collection template when one fits. The query parameter model is a shorthand for "
                    + "models.DESCRIPTION.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(
                    mediaType = "application/json",
                    examples = @ExampleObject(value = ApiExamples.DESCRIPTION_REQUEST)))
    @ApiResponses({
            @ApiResponse(
                    responseCode = "202",
                    description = "Job accepted (or the identical active job reused). Poll the job in Location.",
                    headers = @Header(name = "Location", description = "URL of the job"),
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = ApiExamples.TICKET)))
    })
    @PutMapping(path = "/description", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> generate(@PathVariable String externalId,
            @RequestParam(name = "model", required = false) @Nullable String model,
            @RequestBody(required = false) Dtos.@Nullable DescriptionRequest request) {
        Dtos.DescriptionRequest body = request == null ? new Dtos.DescriptionRequest(null, null, null, null, null)
                : request;
        return accepted(descriptions.submit(ExternalId.of(externalId), body.toDomain(model)));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_DESCRIPTIONS,
            summary = "Latest description",
            description = "format=hal (default) returns the HAL resource with links to the structured data it was "
                    + "written from; format=allegro returns the exact Allegro description JSON (needs gallery URLs "
                    + "for every image, otherwise 409); format=html returns a simple HTML page with a lang attribute.")
    @ApiResponses(
            @ApiResponse(
                    responseCode = "200",
                    description = "The description in the requested format",
                    content = {
                        @Content(
                                mediaType = "application/hal+json",
                                examples = @ExampleObject(name = "hal", value = ApiExamples.DESCRIPTION)),
                        @Content(
                                mediaType = "application/json",
                                examples = @ExampleObject(name = "allegro", value = ApiExamples.ALLEGRO)),
                        @Content(mediaType = "text/html")
                    }))
    @GetMapping("/description")
    public ResponseEntity<?> latestDescription(@PathVariable String externalId,
            @RequestParam(name = "format", defaultValue = "hal") String format) {
        return render(descriptions.latest(ExternalId.of(externalId)), format);
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_DESCRIPTIONS,
            summary = "Description version history",
            description = "Every generated version, newest first, without the sections; `count` is the number of "
                    + "versions. Empty while no description was generated.")
    @ApiResponses(
            @ApiResponse(
                    responseCode = "200",
                    description = "OK",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = ApiExamples.DESCRIPTION_VERSIONS))))
    @GetMapping("/description/versions")
    public Map<String, @Nullable Object> descriptionVersions(@PathVariable String externalId) {
        return Responses.descriptionVersions(externalId, descriptions.versions(ExternalId.of(externalId)));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_DESCRIPTIONS,
            summary = "One description version",
            description = "Same formats as the latest description: `format=hal` (default), `allegro` or `html`.")
    @GetMapping("/description/versions/{version}")
    public ResponseEntity<?> descriptionVersion(@PathVariable String externalId, @PathVariable int version,
            @RequestParam(name = "format", defaultValue = "hal") String format) {
        return render(descriptions.version(ExternalId.of(externalId), version), format);
    }

    private ResponseEntity<?> render(DescriptionView view, String format) {
        return switch (format) {
            case "hal", "json" -> ResponseEntity.ok().contentType(MediaType.valueOf("application/hal+json"))
                    .body(Responses.description(view));
            case "allegro" -> ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                    .body(allegro.render(view.description().sections(), view.galleryUrls()));
            case "html" -> {
                StructuredData data = structured.version(view.description().externalId(),
                        view.description().structuredDataVersion());
                yield ResponseEntity.ok().contentType(new MediaType("text", "html",
                        java.nio.charset.StandardCharsets.UTF_8))
                        .body(html.render(view.description().sections(), view.description().language(),
                                Responses.displayUrls(data, view.galleryUrls())));
            }
            default -> throw new InvalidInputException("format must be hal, allegro or html");
        };
    }
}
