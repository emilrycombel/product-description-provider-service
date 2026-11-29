package pl.descgen.rest;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.tags.Tag;
import org.junit.jupiter.api.Test;

class OpenApiDocumentationTest {

    private final OpenApiDocumentation documentation = new OpenApiDocumentation();

    @Test
    void documentNamesTheServiceItsTagsAndTheProblemSchema() {
        OpenAPI api = documentation.pdsOpenApi();

        assertThat(api.getInfo().getTitle()).isEqualTo("Product Description Provider Service");
        assertThat(api.getInfo().getDescription()).contains("202 Accepted", "No authentication");
        assertThat(api.getTags()).extracting(Tag::getName).contains(OpenApiDocumentation.TAG_STRUCTURED,
                OpenApiDocumentation.TAG_DESCRIPTIONS, OpenApiDocumentation.TAG_JOBS, OpenApiDocumentation.TAG_LLM,
                OpenApiDocumentation.TAG_PROMPTS, OpenApiDocumentation.TAG_CATEGORIES,
                OpenApiDocumentation.TAG_TEMPLATES);
        assertThat(api.getComponents().getSchemas()).containsKey(OpenApiDocumentation.PROBLEM_SCHEMA);
        assertThat(OpenApiDocumentation.problemSchema().getProperties()).containsKeys("code", "details", "relatedId");
    }

    @Test
    void everyOperationGetsTheProblemResponsesWithoutLosingItsOwn() {
        Operation documented = new Operation().responses(new ApiResponses()
                .addApiResponse("409", new ApiResponse().description("specific")));
        Operation bare = new Operation();
        OpenAPI api = new OpenAPI().paths(new Paths()
                .addPathItem("/api/v1/a", new PathItem().get(documented))
                .addPathItem("/api/v1/b", new PathItem().post(bare)));

        documentation.problemResponses().customise(api);

        assertThat(documented.getResponses()).containsKeys("400", "404", "409", "422");
        assertThat(documented.getResponses().get("409").getDescription()).isEqualTo("specific");
        assertThat(bare.getResponses().get("404").getContent()).containsKey(OpenApiDocumentation.PROBLEM_JSON);
    }

    @Test
    void documentsWithoutPathsAreLeftAlone() {
        OpenAPI empty = new OpenAPI();

        documentation.problemResponses().customise(empty);

        assertThat(empty.getPaths()).isNull();
    }
}
