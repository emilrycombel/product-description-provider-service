package pl.descgen.llm;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.findAll;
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
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.description.Gpsr;
import pl.descgen.core.description.SectionKind;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.llm.ProbeResult;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.port.out.DescriptionPromptInput;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.ImageAnalysis;
import pl.descgen.core.product.ImageRole;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.Provenance;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.testing.CoreWorld;

/** Less common paths of the LLM adapter: other server shapes, busy endpoints and tolerant parsing. */
@WireMockTest
class LlmEdgeCasesTest {

    private static String completion(String content) {
        return ModelOutput.json(Map.of("id", "c", "object", "chat.completion", "created", 1, "model", "m",
                "choices", List.of(Map.of("index", 0, "finish_reason", "stop",
                        "message", Map.of("role", "assistant", "content", content))),
                "usage", Map.of("prompt_tokens", 1, "completion_tokens", 1, "total_tokens", 2)));
    }

    private static LlmEndpoint endpoint(String baseUrl, int maxConcurrency) {
        return new LlmEndpoint("lm", LlmProvider.LM_STUDIO, URI.create(baseUrl), null, Map.of(),
                Duration.ofSeconds(5), maxConcurrency, 1);
    }

    private static ResolvedModel model(LlmEndpoint endpoint, Set<Capability> capabilities) {
        return new ResolvedModel(new LlmModel("m", "lm", "remote", new ModelParameters(null, null, 0),
                capabilities, 1), endpoint);
    }

    @Test
    void listsModelsInEitherShapeWithoutAnApiKey(WireMockRuntimeInfo wm) {
        stubFor(get(urlEqualTo("/v1/models")).willReturn(okJson("{\"models\":[\"x\",\" \",{\"id\":\"y\"},{}]}")));

        List<String> models = new LangChain4jGateway(Clock.systemUTC(), Duration.ofSeconds(1))
                .listRemoteModels(endpoint(wm.getHttpBaseUrl() + "/v1/", 1));

        assertThat(models).containsExactly("x", "y");
    }

    @Test
    void unreachableModelListsAreTransient() {
        LangChain4jGateway gateway = new LangChain4jGateway(Clock.systemUTC(), Duration.ofSeconds(1));

        assertThatThrownBy(() -> gateway.listRemoteModels(endpoint("http://127.0.0.1:9/v1", 1)))
                .isInstanceOf(TransientFailureException.class);
    }

    @Test
    void probeReportsJsonModeAndAMissingVisionCapability(WireMockRuntimeInfo wm) {
        stubFor(post(urlEqualTo("/v1/chat/completions")).atPriority(1)
                .withRequestBody(containing("data:image/png"))
                .willReturn(aResponse().withStatus(400).withBody("{}")));
        stubFor(post(urlEqualTo("/v1/chat/completions")).atPriority(2)
                .willReturn(okJson(completion("{\"texts\":[\"ok\"]}"))));
        LangChain4jGateway gateway = new LangChain4jGateway(Clock.systemUTC(), Duration.ofSeconds(1));

        ProbeResult probe = gateway.probe(model(endpoint(wm.getHttpBaseUrl() + "/v1", 2),
                Set.of(Capability.VISION)));

        assertThat(probe.ok()).isTrue();
        assertThat(probe.working()).containsExactly(Capability.JSON_MODE);
    }

    @Test
    void busyEndpointsFailTransiently() throws Exception {
        CountDownLatch received = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            // answers only when the test says so, so the first call provably holds the only permit
            Thread serving = Thread.ofVirtual().start(() -> answerWhenReleased(server, received, release));
            LangChain4jGateway gateway = new LangChain4jGateway(Clock.systemUTC(), Duration.ofMillis(100));
            ResolvedModel single = model(endpoint("http://127.0.0.1:" + server.getLocalPort() + "/v1", 1), Set.of());
            CompletableFuture<List<String>> first = CompletableFuture.supplyAsync(
                    () -> gateway.polish(List.of("a"), "S", "pl-PL", single));
            try {
                assertThat(received.await(5, TimeUnit.SECONDS)).as("first request reached the server").isTrue();

                assertThatThrownBy(() -> gateway.polish(List.of("b"), "S", "pl-PL", single))
                        .isInstanceOf(TransientFailureException.class).hasMessageContaining("busy");
            } finally {
                release.countDown();
                assertThat(first.get(10, TimeUnit.SECONDS)).containsExactly("ok");
                serving.join(Duration.ofSeconds(5));
            }
        }
    }

    private static void answerWhenReleased(ServerSocket server, CountDownLatch received, CountDownLatch release) {
        try (Socket socket = server.accept()) {
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(),
                    StandardCharsets.UTF_8));
            int length = 0;
            for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) {
                if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                    length = Integer.parseInt(line.substring(line.indexOf(':') + 1).strip());
                }
            }
            if (in.skip(length) < 0) {
                return;
            }
            received.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) {
                return;
            }
            byte[] body = completion("{\"texts\":[\"ok\"]}").getBytes(StandardCharsets.UTF_8);
            OutputStream out = socket.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n"
                    + "Content-Length: " + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(body);
            out.flush();
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException("test server failed", e);
        }
    }

    @Test
    void descriptionPromptsDescribeFactsAndImages(WireMockRuntimeInfo wm) {
        stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(okJson(completion(
                "{\"title\":\"Szkło hartowane do iPhone 16\",\"description\":{\"sections\":[]}}"))));
        CoreWorld world = new CoreWorld();
        StructuredData base = world.storeData("P", CoreWorld.GLASS, Map.of());
        List<Fact> facts = List.of(
                new Fact("brand", List.of("Spigen"), null, List.of(Provenance.manual()), 1.0),
                new Fact("thickness", List.of("0.33"), "mm", List.of(Provenance.manual()), 1.0),
                new Fact("compatibleModels", List.of("iPhone 16", "iPhone 16 Pro"), null,
                        List.of(Provenance.manual()), 1.0));
        List<ProductImage> images = List.of(
                new ProductImage("img-1", "a", 0, 1, 1, List.of(), "image/jpeg",
                        new ImageAnalysis(ImageRole.PRODUCT_ONLY, List.of("glass"))),
                new ProductImage("img-2", "b", 0, 1, 1, List.of(), "image/jpeg", null));
        StructuredData data = new StructuredData(base.id(), base.externalId(), 1, base.sourceBundleId(),
                base.categoryId(), facts, List.of(), images, List.of(), Map.of(), base.createdAt());

        DescriptionDraft draft = new LangChain4jGateway(Clock.systemUTC(), Duration.ofSeconds(1))
                .generateDescription(new DescriptionPromptInput("Prompt", data, "pl-PL", images, List.of(), null),
                        model(endpoint(wm.getHttpBaseUrl() + "/v1", 1), Set.of()));

        assertThat(draft.sections()).isEmpty();
        verify(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(containing("PRODUCT_ONLY"))
                .withRequestBody(containing("0.33")));
    }

    @Test
    void parsingToleratesProseAndRejectsNonJson() {
        assertThat(ModelOutput.parse("Sure! {\"a\": 1} Hope that helps.").get("a").asInt()).isEqualTo(1);
        assertThatThrownBy(() -> ModelOutput.parse(" ")).isInstanceOf(TransientFailureException.class)
                .hasMessageContaining("empty");
        assertThatThrownBy(() -> ModelOutput.parse(null)).isInstanceOf(TransientFailureException.class);
        assertThatThrownBy(() -> ModelOutput.parse("no json here")).hasMessageContaining("no JSON object");
        assertThatThrownBy(() -> ModelOutput.parse("} backwards {")).hasMessageContaining("no JSON object");
        assertThatThrownBy(() -> ModelOutput.parse("{\"a\": }")).hasMessageContaining("not valid JSON");
    }

    @Test
    void oddValuesFallBackToDefaults() {
        assertThat(ModelOutput.categoryChoice(ModelOutput.parse("{\"categoryId\": \"../etc\", \"confidence\": "
                + "\"high\"}")).categoryId()).isNull();
        assertThat(ModelOutput.polished(ModelOutput.parse("{\"texts\": \"one\"}"))).isEmpty();
        assertThat(ModelOutput.facts(ModelOutput.parse("{\"facts\": {}}"), s -> Provenance.manual())).isEmpty();
        assertThat(ModelOutput.enumValue(ModelOutput.parse("{\"kind\": \"nonsense\"}"), "kind", SectionKind.class,
                SectionKind.OTHER)).isEqualTo(SectionKind.OTHER);
        assertThat(ModelOutput.strings(ModelOutput.parse("{\"list\": [\"a\", \"\"]}"), "list")).containsExactly("a");
        assertThat(ModelOutput.text(ModelOutput.parse("{\"t\": null}"), "t")).isNull();

        DescriptionDraft draft = ModelOutput.description(ModelOutput.parse("""
                {"title": "x", "description": {"sections": [{"items": [{"type": "TEXT", "content": "<p>a</p>"}]},
                 {"items": "none"}]}, "section_meta": "none",
                 "gpsr": {"manufacturer": {"address": "nowhere"}, "responsible_person_eu": "n/a"}}"""));
        assertThat(draft.sections()).extracting(s -> s.kind()).containsExactly(SectionKind.INTRO, SectionKind.FEATURES);
        assertThat(draft.gpsr().manufacturer()).isNull();
        assertThat(draft.gpsr().responsiblePersonEu()).isNull();
        assertThat(draft.gpsr().verificationStatus()).isEqualTo(Gpsr.VerificationStatus.REQUIRES_REVIEW);
    }

    @Test
    void failureTranslationKeepsDomainErrorsAndNamesTheType() {
        InvalidInputException invalid = new InvalidInputException("X", "bad");

        assertThat(Failures.translate("call", invalid)).isSameAs(invalid);
        assertThat(Failures.translate("call", new IllegalStateException()).getMessage())
                .contains("IllegalStateException").doesNotContain("null");
    }

    @Test
    void probeNeedsAnAnswerThatFollowsTheSchema(WireMockRuntimeInfo wm) {
        LangChain4jGateway gateway = new LangChain4jGateway(Clock.systemUTC(), Duration.ofSeconds(1));
        ResolvedModel schema = model(endpoint(wm.getHttpBaseUrl() + "/v1", 1), Set.of(Capability.JSON_SCHEMA));
        for (String answer : List.of("{}", "{\"texts\": []}", "{\"texts\": [1]}")) {
            stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(okJson(completion(answer))));

            ProbeResult probe = gateway.probe(schema);

            assertThat(probe.ok()).isTrue();
            assertThat(probe.working()).as(answer).isEmpty();
        }
    }

    @Test
    void structuredValuesWhereTextBelongsAreRetryableModelFailures() {
        assertThatThrownBy(() -> ModelOutput.text(ModelOutput.parse("{\"t\": {\"a\": 1}}"), "t"))
                .isInstanceOf(TransientFailureException.class).hasMessageContaining("where text belongs");
        assertThatThrownBy(() -> ModelOutput.polished(ModelOutput.parse("{\"texts\": [[\"a\"]]}")))
                .isInstanceOf(TransientFailureException.class);
        assertThatThrownBy(() -> ModelOutput.strings(ModelOutput.parse("{\"l\": [{}]}"), "l"))
                .isInstanceOf(TransientFailureException.class);
    }
}
