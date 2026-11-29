package pl.descgen.rest;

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

    @PutMapping(path = "/structured-data", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> extract(@PathVariable String externalId,
            @RequestBody Dtos.ExtractionRequest request) {
        return accepted(structured.submitExtraction(ExternalId.of(externalId), request.toDomain()));
    }

    @GetMapping("/structured-data")
    public Map<String, @Nullable Object> latestStructuredData(@PathVariable String externalId) {
        ExternalId id = ExternalId.of(externalId);
        return Responses.structuredData(structured.latest(id), structured.galleryUrls(id));
    }

    @GetMapping("/structured-data/versions/{version}")
    public Map<String, @Nullable Object> structuredDataVersion(@PathVariable String externalId,
            @PathVariable int version) {
        ExternalId id = ExternalId.of(externalId);
        // image ids are per version: an older version gets the stored URLs matched by image content
        StructuredData data = structured.version(id, version);
        return Responses.structuredData(data, structured.galleryUrls(data));
    }

    /** JSON Merge Patch of facts: a list sets values, {@code null} removes the key. */
    @PatchMapping(path = "/structured-data", consumes = {"application/merge-patch+json",
        MediaType.APPLICATION_JSON_VALUE})
    public Map<String, @Nullable Object> patchFacts(@PathVariable String externalId,
            @RequestBody Map<String, @Nullable List<String>> changes) {
        Map<String, Optional<List<String>>> domain = new LinkedHashMap<>();
        changes.forEach((key, values) -> domain.put(key, Optional.ofNullable(values)));
        ExternalId id = ExternalId.of(externalId);
        return Responses.structuredData(structured.patchFacts(id, domain), structured.galleryUrls(id));
    }

    @PutMapping(path = "/category", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, @Nullable Object> setCategory(@PathVariable String externalId,
            @RequestBody Dtos.CategoryRequest request) {
        ExternalId id = ExternalId.of(externalId);
        return Responses.structuredData(structured.setCategory(id, CategoryId.of(request.categoryId())),
                structured.galleryUrls(id));
    }

    @PutMapping(path = "/images/{imageId}/gallery-url", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> setGalleryUrl(@PathVariable String externalId, @PathVariable String imageId,
            @RequestBody Dtos.GalleryUrlRequest request) {
        structured.setGalleryUrl(ExternalId.of(externalId), imageId, request.url());
        return ResponseEntity.noContent().build();
    }

    @PutMapping(path = "/description", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> generate(@PathVariable String externalId,
            @RequestParam(name = "model", required = false) @Nullable String model,
            @RequestBody(required = false) Dtos.@Nullable DescriptionRequest request) {
        Dtos.DescriptionRequest body = request == null ? new Dtos.DescriptionRequest(null, null, null, null, null)
                : request;
        return accepted(descriptions.submit(ExternalId.of(externalId), body.toDomain(model)));
    }

    @GetMapping("/description")
    public ResponseEntity<?> latestDescription(@PathVariable String externalId,
            @RequestParam(name = "format", defaultValue = "hal") String format) {
        return render(descriptions.latest(ExternalId.of(externalId)), format);
    }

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
