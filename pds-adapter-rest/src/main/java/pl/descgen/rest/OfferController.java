package pl.descgen.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.net.URI;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.offer.OfferSubmissionResult;
import pl.descgen.core.port.in.OfferUseCases;

/** Existing Allegro offers: ingestion as versions, their audit scores and optimization hints. */
@RestController
@RequestMapping(Responses.API + "/offers")
public class OfferController {

    static final int MAX_LIMIT = 500;

    private final OfferUseCases offers;

    public OfferController(OfferUseCases offers) {
        this.offers = offers;
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_OFFERS,
            summary = "Ingest an offer and start its audit",
            description = "Stores the offer as a new version and starts the analysis: the audit model scores the "
                    + "title, description and gallery (OFFER_AUDIT), then the optimization model writes hints "
                    + "(OFFER_OPTIMIZATION). Images are URLs the service fetches or inline base64; the models see "
                    + "them only if they have VISION. If the content equals the latest version's and that analysis "
                    + "has not failed, nothing starts and the answer is 200 with `unchanged: true`; send "
                    + "`force: true` (or `?force=true`) to analyse it again as a new version, e.g. with other "
                    + "models. While an analysis of the offer is running, a new one is refused with 409.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            content = @Content(
                    mediaType = "application/json",
                    examples = @ExampleObject(value = ApiExamples.OFFER_REQUEST)))
    @ApiResponses({
            @ApiResponse(
                    responseCode = "202",
                    description = "New version stored and its audit queued. Poll the job in Location or the version.",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = ApiExamples.OFFER_SUBMISSION))),
            @ApiResponse(
                    responseCode = "200",
                    description = "Nothing changed since the latest version; no analysis started.")
    })
    @PutMapping(path = "/{offerId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, @Nullable Object>> submit(@PathVariable String offerId,
            @RequestParam(defaultValue = "false") boolean force, @RequestBody OfferRequest request) {
        OfferSubmissionResult result = offers.submit(request.toDomain(offerId, force));
        Map<String, @Nullable Object> body = OfferResponses.submission(result);
        if (result.unchanged()) {
            return ResponseEntity.ok(body);
        }
        return ResponseEntity.accepted().location(URI.create(Responses.API + "/jobs/" + result.jobId())).body(body);
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_OFFERS,
            summary = "Analyse the latest version again",
            description = "Copies the latest version's content into a new version and starts its analysis, e.g. "
                    + "after configuring other models or editing a prompt. The copy keeps the linked product's "
                    + "data version; resending the offer with `force` uses the product's latest data instead. The "
                    + "body may choose models per stage: {\"models\": {\"OFFER_AUDIT\": \"gpt\"}}.")
    @ApiResponses(
            @ApiResponse(
                    responseCode = "202",
                    description = "New version stored and its audit queued.",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = ApiExamples.OFFER_SUBMISSION))))
    @PostMapping(path = "/{offerId}:reanalyse")
    public ResponseEntity<Map<String, @Nullable Object>> reanalyse(@PathVariable String offerId,
            @RequestBody(required = false) @Nullable Map<String, Map<String, String>> body) {
        Map<String, String> models = body == null ? null : body.get("models");
        OfferSubmissionResult result = offers.reanalyse(ExternalId.of(offerId), Dtos.models(models));
        return ResponseEntity.accepted().location(URI.create(Responses.API + "/jobs/" + result.jobId()))
                .body(OfferResponses.submission(result));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_OFFERS,
            summary = "Offers",
            description = "The latest version of each offer, most recently ingested first, with its score and status.")
    @GetMapping
    public Map<String, @Nullable Object> list(@RequestParam(defaultValue = "50") int limit) {
        return OfferResponses.list(offers.offers(Math.max(1, Math.min(limit, MAX_LIMIT))));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_OFFERS,
            summary = "Latest version of an offer",
            description = "Content, status, the audit (scores, the model's full answer, the service's checks) and the "
                    + "optimization hints of the newest version.")
    @ApiResponses(
            @ApiResponse(
                    responseCode = "200",
                    description = "OK",
                    content = @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = ApiExamples.OFFER_VERSION))))
    @GetMapping("/{offerId}")
    public Map<String, @Nullable Object> latest(@PathVariable String offerId) {
        return OfferResponses.view(offers.latest(ExternalId.of(offerId)));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_OFFERS,
            summary = "Offer version history",
            description = "Every version, newest first, with its score, recommended action and status.")
    @GetMapping("/{offerId}/versions")
    public Map<String, @Nullable Object> versions(@PathVariable String offerId) {
        return OfferResponses.versions(offerId, offers.versions(ExternalId.of(offerId)));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_OFFERS,
            summary = "One offer version",
            description = "A specific version with its content and analysis, as in the latest-version response.")
    @GetMapping("/{offerId}/versions/{version}")
    public Map<String, @Nullable Object> version(@PathVariable String offerId, @PathVariable int version) {
        return OfferResponses.view(offers.version(ExternalId.of(offerId), version));
    }

    @Operation(
            tags = OpenApiDocumentation.TAG_OFFERS,
            summary = "Inline image of an offer version",
            description = "The bytes of an image that was sent inline (base64), by gallery position.")
    @GetMapping("/{offerId}/versions/{version}/images/{position}")
    public ResponseEntity<byte[]> image(@PathVariable String offerId, @PathVariable int version,
            @PathVariable int position) {
        ImageBlob image = offers.image(ExternalId.of(offerId), version, position);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.mediaType()))
                .header("X-Content-Type-Options", "nosniff").body(image.bytes());
    }
}
