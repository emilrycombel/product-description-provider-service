package pl.descgen.rest;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.tags.Tag;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The OpenAPI document served at {@code /v3/api-docs} (Swagger UI at {@code /swagger-ui.html}).
 * Operations are described on the controllers; this class adds the document header, the tag
 * descriptions and the problem-details responses every operation may return.
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiDocumentation {

    static final String TAG_STRUCTURED = "Structured data";
    static final String TAG_DESCRIPTIONS = "Descriptions";
    static final String TAG_JOBS = "Jobs";
    static final String TAG_LLM = "LLM configuration";
    static final String TAG_PROMPTS = "Prompts";
    static final String TAG_CATEGORIES = "Categories";
    static final String TAG_TEMPLATES = "Collection templates";
    static final String TAG_OFFERS = "Offer audit";

    static final String PROBLEM_SCHEMA = "Problem";
    static final String PROBLEM_JSON = "application/problem+json";

    /** Errors any operation can answer with, mapped by {@code ProblemHandler}. */
    static final Map<String, String> PROBLEMS = problems();

    private static Map<String, String> problems() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("400", "Invalid input: malformed JSON, an unknown enum value or a value the domain refuses."
                + " `code` names the rule, `details` lists individual violations.");
        out.put("404", "The product, version, job, model, prompt, category or template does not exist.");
        out.put("409", "Conflict: a job of this kind is already running for the product (`relatedId` is its id),"
                + " a concurrent write took the same version (retry), an offer is still being analysed, or gallery"
                + " URLs are missing for the Allegro rendering.");
        out.put("422", "No usable model for a stage: no default, an unknown model, a missing capability, or an"
                + " endpoint that would send its API key over plain http.");
        return Map.copyOf(out);
    }

    @Bean
    OpenAPI pdsOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Product Description Provider Service")
                        .version("v1")
                        .description("""
                                Turns multi-supplier, multi-language product data into structured facts, assigns an \
                                Allegro category and generates Polish descriptions (Allegro JSON and HTML).

                                **Asynchronous work.** Extraction, description generation and category import answer \
                                `202 Accepted` with a job ticket and a `Location` header pointing at \
                                `GET /api/v1/jobs/{jobId}`. Poll it until `status` is `SUCCEEDED` (follow \
                                `_links.result`) or `FAILED` (read `error`). Repeating an identical request while \
                                its job is active returns the same ticket.

                                **Versions.** Structured data and descriptions are immutable versions; every change \
                                creates a new one. A description links the structured-data version it was written \
                                from (`describedby`) and says whether newer data exists (`stale`).

                                **No authentication.** This is an internal service: expose it only on a trusted \
                                network.""")
                        .license(new License().name("Proprietary")))
                .tags(List.of(
                        tag(TAG_STRUCTURED, "Extract, read and correct a product's structured data."),
                        tag(TAG_DESCRIPTIONS, "Generate and render descriptions (HAL JSON, Allegro JSON, HTML)."),
                        tag(TAG_JOBS, "Follow asynchronous work."),
                        tag(TAG_LLM, "Named LLM endpoints, the models on them and the default model per stage."),
                        tag(TAG_PROMPTS, "Versioned system prompts per stage and their assignment to categories."),
                        tag(TAG_CATEGORIES, "Allegro category tree import, category prompts and variant keys."),
                        tag(TAG_TEMPLATES, "Descriptions reused for sibling products of one collection."),
                        tag(TAG_OFFERS, "Score existing Allegro offers and get optimization hints per version.")))
                .components(new Components().addSchemas(PROBLEM_SCHEMA, problemSchema()));
    }

    /** Adds the shared problem responses to every operation that does not describe them itself. */
    @Bean
    OpenApiCustomizer problemResponses() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().values()
                    .forEach(path -> path.readOperations().forEach(OpenApiDocumentation::addProblems));
        };
    }

    static void addProblems(Operation operation) {
        if (operation.getResponses() == null) {
            operation.setResponses(new ApiResponses());
        }
        PROBLEMS.forEach((status, description) -> operation.getResponses().computeIfAbsent(status,
                s -> new ApiResponse().description(description).content(new Content().addMediaType(PROBLEM_JSON,
                        new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + PROBLEM_SCHEMA))))));
    }

    static ObjectSchema problemSchema() {
        ObjectSchema problem = new ObjectSchema();
        problem.description("RFC 9457 problem details.")
                .addProperty("type", new StringSchema().example("about:blank"))
                .addProperty("title", new StringSchema().example("JOB_ALREADY_RUNNING"))
                .addProperty("status", new IntegerSchema().example(409))
                .addProperty("detail", new StringSchema().example("a EXTRACTION job is already active"))
                .addProperty("instance", new StringSchema().example("/api/v1/products/SKU-1/structured-data"))
                .addProperty("code", new StringSchema().example("JOB_ALREADY_RUNNING")
                        .description("Stable machine-readable reason."))
                .addProperty("details", new ArraySchema().items(new StringSchema())
                        .description("Individual violations, when there are several."))
                .addProperty("relatedId", new StringSchema()
                        .description("For JOB_ALREADY_RUNNING: the id of the active job."));
        return problem;
    }

    private static Tag tag(String name, String description) {
        return new Tag().name(name).description(description);
    }
}
