package pl.descgen.llm;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.extraction.ProductIdentity;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.llm.ProbeResult;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.port.out.DescriptionPromptInput;
import pl.descgen.core.product.ExtractedFact;
import pl.descgen.core.product.SourceBundle;
import pl.descgen.core.testing.CoreWorld;
import tools.jackson.databind.json.JsonMapper;

@WireMockTest
class LangChain4jGatewayTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private LangChain4jGateway gateway;
    private ResolvedModel schemaModel;
    private ResolvedModel plainModel;

    @BeforeEach
    void setUp(WireMockRuntimeInfo wiremock) {
        gateway = new LangChain4jGateway(Clock.systemUTC(), Duration.ofSeconds(5));
        LlmEndpoint endpoint = new LlmEndpoint("lm", LlmProvider.LM_STUDIO,
                URI.create(wiremock.getHttpBaseUrl() + "/v1"), new ApiKey("k"), Map.of("X-Test", "1"),
                Duration.ofSeconds(5), 2, 1);
        schemaModel = new ResolvedModel(new LlmModel("schema", "lm", "qwen", new ModelParameters(0.1, 500, 0),
                Set.of(Capability.JSON_SCHEMA, Capability.VISION), 1), endpoint);
        plainModel = new ResolvedModel(new LlmModel("plain", "lm", "bielik", new ModelParameters(null, null, 0),
                Set.of(), 1), endpoint);
    }

    private static void answer(String content) {
        String body = JSON.writeValueAsString(Map.of("id", "c", "object", "chat.completion", "created", 1,
                "model", "m", "choices", List.of(Map.of("index", 0, "finish_reason", "stop",
                        "message", Map.of("role", "assistant", "content", content))),
                "usage", Map.of("prompt_tokens", 1, "completion_tokens", 1, "total_tokens", 2)));
        stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(okJson(body)));
    }

    @Test
    void identifiesTheProductUsingTheJsonSchema() {
        answer("{\"productType\":\"screen protector\",\"brand\":\"Spigen\",\"categoryKeywordsPl\":[\"szkło\"]}");

        ProductIdentity identity = gateway.identifyProduct(List.of("Panzerglas"), "System", schemaModel);

        assertThat(identity.productType()).isEqualTo("screen protector");
        verify(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", equalTo("Bearer k"))
                .withHeader("X-Test", equalTo("1"))
                .withRequestBody(containing("json_schema"))
                .withRequestBody(containing("product_identity"))
                .withRequestBody(containing("Output contract")));
    }

    @Test
    void extractsFactsWithProvenance() {
        answer("{\"language\":\"de\",\"facts\":[{\"key\":\"hardness\",\"value\":\"9H\",\"subject\":\"PRODUCT\","
                + "\"snippet\":\"9H\"},{\"key\":\"color\",\"value\":\"schwarz\",\"subject\":\"PRODUCT\","
                + "\"snippet\":\"Härte schwarz\"}]}");
        SourceBundle source = new SourceBundle("hurt-a", null, List.of("Panzerglas 9H"), List.of("Härte schwarz"),
                List.of());

        List<ExtractedFact> facts = gateway.extractTextFacts(source, new ProductIdentity("glass", null, null),
                "System", plainModel);

        assertThat(facts).hasSize(2);
        assertThat(facts.get(0).provenance().field().name()).isEqualTo("TITLE");
        assertThat(facts.get(1).provenance().field().name()).isEqualTo("DESCRIPTION");
        assertThat(facts.get(0).provenance().language()).isEqualTo("de");
        verify(postRequestedFor(urlEqualTo("/v1/chat/completions")).withRequestBody(containing("json_object")));
    }

    @Test
    void sendsImagesAsBase64() {
        answer("{\"role\":\"PRODUCT_ON_DEVICE\",\"depicts\":[\"phone\"],\"facts\":[]}");

        var reading = gateway.analyseImage("img-1", new ImageBlob(new byte[] {1, 2, 3}, "image/jpeg"), "s",
                new ProductIdentity("glass", "Spigen", null), List.of("hardness"), "System", schemaModel);

        assertThat(reading.analysis().depicts()).containsExactly("phone");
        verify(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(containing("data:image/jpeg;base64,AQID")));
    }

    @Test
    void choosesCategoriesAndPolishes() {
        answer("{\"categoryId\":\"3\",\"confidence\":0.9,\"reason\":\"glass\"}");
        var choice = gateway.chooseCategory(new ProductIdentity("glass", null, null), List.of(),
                List.of(new Category(CategoryId.of("3"), null, "Szkła", "A > Szkła", true, false)), "S", schemaModel);
        assertThat(choice.categoryId()).isEqualTo(CategoryId.of("3"));

        answer("{\"texts\":[\"<p>Lepiej</p>\"]}");
        assertThat(gateway.polish(List.of("<p>Dobrze</p>"), "S", "pl-PL", plainModel)).containsExactly("<p>Lepiej</p>");
    }

    @Test
    void generatesDescriptionsAndSendsRepairErrors() {
        answer("""
                {"title": "Szkło hartowane do iPhone 16", "description": {"sections": [{"items": [{"type": "TEXT",
                 "content": "<h1>A</h1>"}]}]}, "section_meta": [{"section_key": "intro", "kind": "INTRO"}],
                 "gpsr": {"safety_information_pl": "x", "verification_status": "REQUIRES_REVIEW"},
                 "validation_warnings": []}""");
        CoreWorld world = new CoreWorld();
        var data = world.storeData("P", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));
        DescriptionDraft previous = CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457");

        DescriptionDraft draft = gateway.generateDescription(new DescriptionPromptInput("Prompt", data, "pl-PL",
                List.of(), List.of("title too long"), previous), schemaModel);

        assertThat(draft.sections()).hasSize(1);
        verify(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(containing("title too long"))
                .withRequestBody(containing("allegro_description")));
    }

    @Test
    void mapsServerErrors(WireMockRuntimeInfo wiremock) {
        stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(aResponse().withStatus(503).withBody("{}")));
        assertThatThrownBy(() -> gateway.polish(List.of("a"), "S", "pl-PL", plainModel))
                .isInstanceOf(TransientFailureException.class);

        stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(aResponse().withStatus(401).withBody("{}")));
        assertThatThrownBy(() -> gateway.polish(List.of("a"), "S", "pl-PL", plainModel))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("plain");
    }

    @Test
    void listsRemoteModelsAndProbes() {
        stubFor(get(urlEqualTo("/v1/models")).willReturn(okJson("{\"data\":[{\"id\":\"b\"},{\"id\":\"a\"}]}")));
        assertThat(gateway.listRemoteModels(schemaModel.endpoint())).containsExactly("a", "b");

        answer("{\"texts\":[\"ok\"]}");
        ProbeResult probe = gateway.probe(schemaModel);
        assertThat(probe.ok()).isTrue();
        assertThat(probe.working()).contains(Capability.JSON_SCHEMA, Capability.VISION);

        stubFor(get(urlEqualTo("/v1/models")).willReturn(aResponse().withStatus(500)));
        assertThatThrownBy(() -> gateway.listRemoteModels(schemaModel.endpoint())).hasMessageContaining("HTTP 500");
        stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(aResponse().withStatus(401).withBody("{}")));
        assertThat(gateway.probe(plainModel).ok()).isFalse();
    }

    @Test
    void unreachableEndpointsFailTransiently() {
        ResolvedModel unreachable = new ResolvedModel(plainModel.model(), new LlmEndpoint("down",
                LlmProvider.LM_STUDIO, URI.create("http://127.0.0.1:9/v1"), null, Map.of(), Duration.ofSeconds(1), 1,
                1));

        assertThatThrownBy(() -> gateway.polish(List.of("a"), "S", "pl-PL", unreachable))
                .isInstanceOf(TransientFailureException.class);
    }

    @Test
    void permitsAreSharedPerEndpointVersion() {
        ChatModels models = new ChatModels();

        assertThat(models.permits(plainModel.endpoint())).isSameAs(models.permits(schemaModel.endpoint()));
        assertThat(models.permits(plainModel.endpoint().withVersion(2)))
                .isNotSameAs(models.permits(plainModel.endpoint()));
        assertThat(models.permits(plainModel.endpoint()).availablePermits()).isEqualTo(2);
    }
}
