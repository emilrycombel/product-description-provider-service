package pl.descgen.llm;

import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.notContaining;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.RawJson;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferContent;
import pl.descgen.core.offer.OfferImage;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferPromptInput;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.Provenance;
import tools.jackson.databind.json.JsonMapper;

@WireMockTest
class OfferCallsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MAIN = "https://a.allegroimg.com/original/main.jpg";

    private LangChain4jGateway gateway;
    private ResolvedModel model;

    @BeforeEach
    void setUp(WireMockRuntimeInfo wiremock) {
        gateway = new LangChain4jGateway(Clock.systemUTC(), Duration.ofSeconds(5));
        LlmEndpoint endpoint = new LlmEndpoint("lm", LlmProvider.LM_STUDIO,
                URI.create(wiremock.getHttpBaseUrl() + "/v1"), null, Map.of(), Duration.ofSeconds(5), 2, 1);
        model = new ResolvedModel(new LlmModel("gpt", "lm", "gpt-x", new ModelParameters(null, null, 0),
                Set.of(Capability.JSON_SCHEMA, Capability.VISION), 1), endpoint);
    }

    private static void answer(String content) {
        String body = JSON.writeValueAsString(Map.of("id", "c", "object", "chat.completion", "created", 1,
                "model", "m", "choices", List.of(Map.of("index", 0, "finish_reason", "stop",
                        "message", Map.of("role", "assistant", "content", content))),
                "usage", Map.of("prompt_tokens", 1, "completion_tokens", 1, "total_tokens", 2)));
        stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(okJson(body)));
    }

    private static OfferPromptInput input() {
        OfferContent content = new OfferContent("Szkło hartowane do iPhone 16 Pro",
                new RawJson("{\"sections\":[{\"items\":[{\"content\":\"<p>Opis</p>\",\"type\":\"TEXT\"}]}]}"),
                List.of(OfferImage.ofUrl(0, URI.create(MAIN)), OfferImage.inline(1, "abc", "image/png")), "10532",
                new RawJson("{\"color\":\"black\"}"), new RawJson("[{\"phrase\":\"szkło iphone 16 pro\"}]"),
                null, null, ExternalId.of("SKU-1"), 2);
        return new OfferPromptInput(ExternalId.of("1728"), content,
                List.of(new Fact("ean", List.of("5901234123457"), null, List.of(Provenance.manual()), 1.0)),
                List.of(new OfferPromptInput.Image(0, MAIN, new ImageBlob(new byte[] {1, 2, 3}, "image/jpeg"), null),
                        new OfferPromptInput.Image(1, "sha256:abc", null, "blocked")),
                LocalDate.of(2026, 12, 8));
    }

    @Test
    void auditSendsTheInputObjectAndTheVisibleImagesWithoutASchema() {
        answer("Here you go: {\"quality_score\": 74, \"title_score\": 80, \"description_score\": 70.4, "
                + "\"gallery_score\": null, \"classification\": \"MINOR\", \"recommended_action\": \"IMPROVE_TITLE\", "
                + "\"score_scope\": \"TEXT_ONLY\", \"issues\": []}");

        OfferAudit audit = gateway.auditOffer(input(), "AUDITOR", model);

        assertThat(audit.qualityScore()).isEqualTo(74);
        assertThat(audit.descriptionScore()).isEqualTo(70);
        assertThat(audit.galleryScore()).isNull();
        assertThat(audit.recommendedAction()).isEqualTo("IMPROVE_TITLE");
        assertThat(audit.result().json()).contains("\"issues\":[]");
        verify(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(containing("AUDITOR"))
                .withRequestBody(containing("Input and output contract"))
                .withRequestBody(containing("Image at position 0"))
                .withRequestBody(containing("data:image/jpeg;base64,AQID"))
                .withRequestBody(containing("pixelsAttached"))
                .withRequestBody(containing("5901234123457"))
                .withRequestBody(containing("auditDate"))
                .withRequestBody(containing("json_object"))
                .withRequestBody(notContaining("json_schema")));
    }

    @Test
    void optimizationCarriesTheAuditAndReadsTheProposals() {
        answer("{\"action\": \"MULTIPLE_IMPROVEMENTS\", \"proposed_title\": \"Szkło hartowane Spigen do iPhone 16\","
                + " \"proposed_description\": {\"sections\": [{\"items\": ["
                + "{\"type\": \"TEXT\", \"content\": \"<p>a</p>\"},"
                + " {\"type\": \"IMAGE\", \"url\": \"" + MAIN + "\"}, {\"type\": \"TEXT\"}]}]}}");
        OfferAudit audit = new OfferAudit(new RawJson("{\"recommended_action\":\"IMPROVE_TITLE\"}"), 60, 50, 70, null,
                "NEEDS_IMPROVEMENT", "IMPROVE_TITLE", "TEXT_ONLY");

        OfferOptimization optimization = gateway.optimizeOffer(input(), audit, "OPTIMIZER", model);

        assertThat(optimization.proposedTitle()).isEqualTo("Szkło hartowane Spigen do iPhone 16");
        List<OfferOptimization.Item> items = optimization.proposedDescription().getFirst().items();
        assertThat(items).extracting(OfferOptimization.Item::content).containsExactly("<p>a</p>", MAIN, "");
        verify(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(containing("OPTIMIZER"))
                .withRequestBody(containing("currentOffer"))
                .withRequestBody(containing("TITLE_ONLY"))
                .withRequestBody(containing("recommended_action")));

        answer("{\"action\": \"KEEP\", \"proposed_title\": null, \"proposed_description\": null}");
        OfferOptimization keep = gateway.optimizeOffer(input(), audit, "OPTIMIZER", model);
        assertThat(keep.proposedTitle()).isNull();
        assertThat(keep.proposedDescription()).isNull();
    }

    @Test
    void answersWithoutTheFieldsTheServiceReadsAreRetried() {
        OfferAudit audit = new OfferAudit(new RawJson("{}"), 60, null, null, null, "MINOR", "KEEP", null);
        for (String bad : List.of("{\"classification\": \"MINOR\", \"recommended_action\": \"KEEP\"}",
                "{\"quality_score\": \"high\", \"classification\": \"MINOR\", \"recommended_action\": \"KEEP\"}",
                "{\"quality_score\": 140, \"classification\": \"GOOD\", \"recommended_action\": \"KEEP\"}",
                "{\"quality_score\": 70, \"title_score\": \"x\", \"classification\": \"MINOR\", "
                        + "\"recommended_action\": \"KEEP\"}",
                "{\"quality_score\": 70, \"recommended_action\": \"KEEP\"}")) {
            answer(bad);
            assertThatThrownBy(() -> gateway.auditOffer(input(), "A", model)).as(bad)
                    .isInstanceOf(TransientFailureException.class);
        }
        for (String bad : List.of("{\"proposed_title\": \"x\"}",
                "{\"action\": \"KEEP\", \"proposed_description\": \"<p>x</p>\"}",
                "{\"action\": \"KEEP\", \"proposed_description\": {\"sections\": [{\"items\": 3}]}}")) {
            answer(bad);
            assertThatThrownBy(() -> gateway.optimizeOffer(input(), audit, "O", model)).as(bad)
                    .isInstanceOf(TransientFailureException.class);
        }
    }

    @Test
    void scopesFollowTheRecommendedAction() {
        assertThat(OfferMessages.scope("IMPROVE_TITLE")).isEqualTo("TITLE_ONLY");
        assertThat(OfferMessages.scope("IMPROVE_DESCRIPTION")).isEqualTo("DESCRIPTION_ONLY");
        assertThat(OfferMessages.scope("IMPROVE_IMAGES")).isEqualTo("IMAGES_ONLY");
        assertThat(OfferMessages.scope("KEEP")).isEqualTo("NONE");
        assertThat(OfferMessages.scope("IMPROVE_BOTH")).isEqualTo("MULTIPLE");
    }
}
