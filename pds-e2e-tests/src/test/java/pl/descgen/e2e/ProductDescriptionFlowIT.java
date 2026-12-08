package pl.descgen.e2e;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import pl.descgen.bootstrap.PdsApplication;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole service over HTTP: configure a model server, import categories, extract structured data
 * from two suppliers, generate a description, render it three ways, and reuse it for a sibling.
 */
@Testcontainers
@SpringBootTest(classes = PdsApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProductDescriptionFlowIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19");

    static final WireMockServer MODEL_SERVER = new WireMockServer(options().dynamicPort());
    static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void startModelServer() throws IOException {
        MODEL_SERVER.start();
        BufferedImage image = new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        for (int x = 0; x < 64; x++) {
            g.setColor(new Color(255 - x * 4, 90, 160));
            g.drawLine(x, 0, x, 48);
        }
        g.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        MODEL_SERVER.stubFor(get(urlEqualTo("/img/1.png"))
                .willReturn(aResponse().withHeader("Content-Type", "image/png").withBody(png.toByteArray())));
        answer("product_identity", "{\"productType\":\"tempered glass screen protector\",\"brand\":\"Spigen\","
                + "\"series\":\"AluminaCore\",\"categoryKeywordsPl\":[\"szkło hartowane\"]}");
        answer("text_facts", "{\"language\":\"de\",\"facts\":["
                + "{\"key\":\"hardness\",\"value\":\"9H\",\"subject\":\"PRODUCT\"},"
                + "{\"key\":\"compatibleModels\",\"value\":\"iPhone 16\",\"subject\":\"PRODUCT\"},"
                + "{\"key\":\"color\",\"value\":\"przezroczysty\",\"subject\":\"PRODUCT\"}]}");
        answer("image_reading", "{\"role\":\"PRODUCT_ON_DEVICE\",\"depicts\":[\"glass on phone\"],\"facts\":["
                + "{\"key\":\"color\",\"value\":\"czarny\",\"subject\":\"CONTEXT\"}]}");
        answer("category_choice", "{\"categoryId\":\"3\",\"confidence\":0.92,\"reason\":\"tempered glass\"}");
        answer("polished_texts", "{\"texts\":[\"<h1>Szkło hartowane Spigen AluminaCore</h1><h2>Do iPhone 16 – "
                + "przezroczysty</h2><p>Pomaga chronić ekran.</p>\"]}");
        // offer steps send no schema; their user messages are told apart by their first words
        answer("Audit this Allegro offer", """
                {"offer_id": "1728", "title_score": 80, "description_score": 70, "gallery_score": null,
                 "quality_score": 74, "score_scope": "TEXT_ONLY", "classification": "MINOR", "confidence": "MEDIUM",
                 "recommended_action": "IMPROVE_DESCRIPTION", "title_feedback": "Tytuł poprawny.",
                 "issues": [{"code": "DESC_THIN", "field": "description", "severity": "MEDIUM",
                   "verification": "CONFIRMED", "evidence": "jedno zdanie", "recommendation": "Dodaj cechy"}],
                 "images": [{"url": "x", "position": 0, "inspection_status": "INSPECTED", "image_score": 70}]}""");
        answer("Optimise this audited Allegro offer", """
                {"offer_id": "1728", "action": "IMPROVE_DESCRIPTION", "proposed_title": null,
                 "proposed_description": {"sections": [{"items": [{"type": "TEXT",
                   "content": "<h1>Szkło hartowane Spigen</h1><p>Twardość 9H.</p>"}]}]},
                 "description_change_summary": "Dodano cechy.", "manual_checks": ["Sprawdź EAN"]}""");
        answer("allegro_description", """
                {"title": "Szkło hartowane do iPhone 16 Spigen AluminaCore 9H",
                 "description": {"sections": [
                   {"items": [{"type": "TEXT", "content": "<h1>Szkło hartowane Spigen AluminaCore</h1><h2>Do iPhone 16 – przezroczysty</h2><p>Pomaga chronić ekran.</p>"}]},
                   {"items": [{"type": "TEXT", "content": "<p><b>Najważniejsze cechy:</b></p><ul><li><b>Twardość:</b> 9H</li></ul>"}]},
                   {"items": [{"type": "TEXT", "content": "<h2>⭐ Twardość 9H</h2><p><b>Ogranicza ryzyko zarysowań.</b></p>"}, {"type": "IMAGE", "image_id": "img-1"}]}]},
                 "section_meta": [{"section_key": "intro", "kind": "INTRO"}, {"section_key": "features", "kind": "FEATURES"},
                   {"section_key": "feature.hardness", "kind": "FEATURE", "feature_key": "hardness", "source_facts": ["hardness"]}],
                 "gpsr": {"confirmed_warnings": [], "suggested_precautions": ["Uważaj na ostre krawędzie."],
                   "safety_information_pl": "Uważaj na ostre krawędzie.", "manufacturer": null,
                   "responsible_person_eu": null, "verification_status": "REQUIRES_REVIEW"},
                 "validation_warnings": ["Brak danych producenta."]}""");
    }

    @AfterAll
    static void stopModelServer() {
        MODEL_SERVER.stop();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("pds.encryption-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
        registry.add("pds.images.allow-private-networks", () -> "true");
        registry.add("pds.worker.poll-interval", () -> "100ms");
    }

    private static void answer(String schemaName, String content) {
        String body = JSON.writeValueAsString(Map.of("id", "c", "object", "chat.completion", "created", 1,
                "model", "qwen", "choices", List.of(Map.of("index", 0, "finish_reason", "stop",
                        "message", Map.of("role", "assistant", "content", content))),
                "usage", Map.of("prompt_tokens", 1, "completion_tokens", 1, "total_tokens", 2)));
        MODEL_SERVER.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(containing(schemaName))
                .willReturn(okJson(body)));
    }

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    /** Every /api endpoint must be in the OpenAPI document, each operation with a summary and a tag. */
    @Test
    void openApiDocumentsEveryEndpoint() throws IOException, InterruptedException {
        JsonNode paths = json("GET", "/v3/api-docs", null).get("paths");
        List<String> missing = new ArrayList<>();
        List<String> checked = new ArrayList<>();
        mappings.getHandlerMethods().keySet().forEach(info -> {
            if (info.getPathPatternsCondition() == null) {
                return;
            }
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                if (!pattern.startsWith("/api/")) {
                    continue;
                }
                for (RequestMethod method : info.getMethodsCondition().getMethods()) {
                    checked.add(method + " " + pattern);
                    JsonNode operation = paths.path(pattern).path(method.name().toLowerCase(Locale.ROOT));
                    if (operation.isMissingNode() || operation.path("summary").asString("").isBlank()
                            || operation.path("tags").isEmpty() || operation.path("responses").path("400")
                            .isMissingNode()) {
                        missing.add(method + " " + pattern);
                    }
                }
            }
        });

        assertThat(missing).as("undocumented operations").isEmpty();
        // the guard against a vacuous pass: the API has over forty operations
        assertThat(checked).hasSizeGreaterThan(40);
        HttpResponse<String> ui = send("GET", "/swagger-ui/index.html", null, null);
        assertThat(ui.statusCode()).isEqualTo(200);
        assertThat(ui.body()).containsIgnoringCase("swagger");
        assertThat(send("GET", "/v3/api-docs.yaml", null, null).body()).contains("openapi: 3.1");
    }

    private HttpResponse<String> send(String method, String path, String body, String contentType)
            throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (contentType != null) {
            request.header("Content-Type", contentType);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode json(String method, String path, String body) throws IOException, InterruptedException {
        HttpResponse<String> response = send(method, path, body, "application/json");
        assertThat(response.statusCode()).as("%s %s -> %s", method, path, response.body()).isLessThan(300);
        return response.body().isEmpty() ? JSON.readTree("{}") : JSON.readTree(response.body());
    }

    private JsonNode awaitJob(JsonNode ticket) throws IOException, InterruptedException {
        String path = ticket.get("_links").get("job").get("href").asString();
        for (int i = 0; i < 200; i++) {
            JsonNode job = json("GET", path, null);
            String status = job.get("status").asString();
            if ("SUCCEEDED".equals(status) || "FAILED".equals(status)) {
                assertThat(status).as("job %s", job).isEqualTo("SUCCEEDED");
                return job;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("job did not finish: " + path);
    }

    @Test
    void fromSupplierDataToAllegroDescriptionAndATemplateForTheSibling() throws Exception {
        String base = MODEL_SERVER.baseUrl();
        json("PUT", "/api/v1/llm-endpoints/wm", "{\"provider\":\"OPENAI_COMPATIBLE\",\"baseUrl\":\"" + base + "/v1\","
                + "\"maxConcurrency\":2}");
        json("PUT", "/api/v1/llm-models/qwen", "{\"endpoint\":\"wm\",\"remoteModelId\":\"qwen\","
                + "\"capabilities\":[\"VISION\",\"JSON_SCHEMA\"]}");
        JsonNode defaults = json("PUT", "/api/v1/llm-defaults",
                "{\"EXTRACTION\":\"qwen\",\"DESCRIPTION\":\"qwen\",\"POLISH\":\"qwen\"}");
        assertThat(defaults.get("POLISH").asString()).isEqualTo("qwen");
        awaitJob(json("POST", "/api/v1/categories:import", """
                [{"id":"1","name":"Elektronika","parent":null,"leaf":false},
                 {"id":"2","name":"Telefony i Akcesoria","parent":{"id":"1"},"leaf":false},
                 {"id":"3","name":"Szkła hartowane","parent":{"id":"2"},"leaf":true},
                 {"id":"4","name":"Etui","parent":{"id":"2"},"leaf":true}]"""));

        String sources = """
                {"sources": [
                  {"supplierId": "hurt-a", "language": "de", "titles": ["Panzerglas iPhone 16 9H"],
                   "images": [{"url": "%s/img/1.png"}]},
                  {"supplierId": "hurt-b", "titles": ["Tempered glass iPhone 16"],
                   "images": [{"url": "%s/img/1.png"}]}]}""".formatted(base, base);
        awaitJob(json("PUT", "/api/v1/products/GLASS-IP16/structured-data", sources));

        JsonNode data = json("GET", "/api/v1/products/GLASS-IP16/structured-data", null);
        assertThat(data.get("categoryId").asString()).isEqualTo("3");
        assertThat(data.get("images")).hasSize(1);
        assertThat(data.toString()).contains("przezroczysty").doesNotContain("czarny");

        awaitJob(json("PUT", "/api/v1/products/GLASS-IP16/description", "{\"polish\": false}"));
        JsonNode description = json("GET", "/api/v1/products/GLASS-IP16/description", null);
        assertThat(description.get("titleLength").asInt()).isEqualTo(description.get("title").asString().length());
        assertThat(description.get("_links").get("describedby").get("href").asString())
                .isEqualTo("/api/v1/products/GLASS-IP16/structured-data/versions/1");
        assertThat(description.get("description").get("sections")).hasSize(3);
        assertThat(description.get("_links").has("template")).isTrue();

        HttpResponse<String> allegro = send("GET", "/api/v1/products/GLASS-IP16/description?format=allegro", null,
                null);
        assertThat(allegro.statusCode()).isEqualTo(409);
        json("PUT", "/api/v1/products/GLASS-IP16/images/img-1/gallery-url",
                "{\"url\": \"https://a.allegroimg.com/original/1.png\"}");
        allegro = send("GET", "/api/v1/products/GLASS-IP16/description?format=allegro", null, null);
        assertThat(allegro.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(allegro.body()).get("sections").get(2).get("items").get(1).get("url").asString())
                .isEqualTo("https://a.allegroimg.com/original/1.png");
        HttpResponse<String> html = send("GET", "/api/v1/products/GLASS-IP16/description?format=html", null, null);
        assertThat(html.body()).contains("<article lang=\"pl-PL\"", "⭐ Twardość 9H");

        awaitJob(json("PUT", "/api/v1/products/GLASS-IP16-SIBLING/structured-data", sources));
        int generations = MODEL_SERVER.findAll(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(containing("allegro_description"))).size();
        awaitJob(json("PUT", "/api/v1/products/GLASS-IP16-SIBLING/description", "{\"polish\": false}"));
        JsonNode sibling = json("GET", "/api/v1/products/GLASS-IP16-SIBLING/description", null);
        assertThat(sibling.get("generation").get("fromTemplate").asBoolean()).isTrue();
        assertThat(MODEL_SERVER.findAll(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(containing("allegro_description")))).hasSize(generations);

        assertThat(send("GET", "/admin/products/GLASS-IP16", null, null).body()).contains("Szkło hartowane");
        assertThat(send("GET", "/actuator/health", null, null).statusCode()).isEqualTo(200);

        JsonNode descriptionVersions = json("GET", "/api/v1/products/GLASS-IP16/description/versions", null);
        int count = descriptionVersions.get("count").asInt();
        assertThat(count).isPositive().isEqualTo(json("GET", "/api/v1/products/GLASS-IP16/description", null)
                .get("versionCount").asInt());
        assertThat(json("GET", "/api/v1/products/GLASS-IP16/structured-data/versions", null).get("count").asInt())
                .isPositive();

        HttpResponse<String> added = send("POST", "/admin/categories/add", "parent=2&id=5&name=%C5%81adowarki&leaf=true",
                "application/x-www-form-urlencoded");
        assertThat(added.statusCode()).isEqualTo(302);
        assertThat(json("GET", "/api/v1/categories?q=%C5%82adowarki", null).get(0).get("path").asString())
                .isEqualTo("Elektronika > Telefony i Akcesoria > Ładowarki");
        assertThat(send("POST", "/admin/categories/2/edit", "name=Telefony", "application/x-www-form-urlencoded")
                .statusCode()).isEqualTo(302);
        assertThat(json("GET", "/api/v1/categories/5", null).get("path").asString())
                .isEqualTo("Elektronika > Telefony > Ładowarki");

        // every admin page renders against the real templates and database
        String template = sibling.get("_links").get("template").get("href").asString()
                .replace("/api/v1/templates/", "/admin/templates/");
        for (String page : List.of("/admin", "/admin/llm", "/admin/prompts", "/admin/categories",
                "/admin/categories?id=2", "/admin/categories?id=5&q=szk%C5%82a", "/admin/templates", template,
                "/admin/products/GLASS-IP16?sd=1&d=1", "/admin/products/GLASS-IP16-SIBLING", "/admin/jobs")) {
            HttpResponse<String> response = send("GET", page, null, null);
            assertThat(response.statusCode()).as(page).isEqualTo(200);
            assertThat(response.body()).as(page).contains("</html>").doesNotContain("NOT_FOUND:", "INVALID_INPUT:");
        }
        assertThat(send("GET", "/admin/products/GLASS-IP16", null, null).body())
                .contains("Description v" + count + " of " + count);
        assertThat(send("GET", "/admin/llm", null, null).body()).contains("Save all defaults");

        exportedTreeImportsBackWithItsRetiredSubtree();
        promptsAndModelsConfigurationTravelAsFiles();
        offersAreAuditedThenOptimisedOnce();
    }

    /** An offer is scored, gets hints, is not analysed again unchanged, and its pages render. */
    private void offersAreAuditedThenOptimisedOnce() throws IOException, InterruptedException {
        String offer = """
                {"name": "Szkło hartowane do iPhone 16", "productId": "GLASS-IP16",
                 "description": {"sections": [{"items": [{"type": "TEXT", "content": "<p>Szkło.</p>"}]}]},
                 "images": [{"url": "%s/img/1.png"}], "category": {"id": "3"}}""".formatted(MODEL_SERVER.baseUrl());
        JsonNode submitted = json("PUT", "/api/v1/offers/1728", offer);
        assertThat(submitted.get("version").asInt()).isEqualTo(1);
        JsonNode version = null;
        for (int i = 0; i < 200; i++) {
            version = json("GET", "/api/v1/offers/1728", null);
            String status = version.get("status").asString();
            if ("DONE".equals(status) || "FAILED".equals(status)) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(version.get("status").asString()).as("offer %s", version).isEqualTo("DONE");
        assertThat(version.get("audit").get("qualityScore").asInt()).isEqualTo(74);
        assertThat(version.get("audit").get("prompt").asString()).isEqualTo("default-offer_audit@1");
        assertThat(version.get("audit").get("checks")).isEmpty();
        assertThat(version.get("optimization").get("action").asString()).isEqualTo("IMPROVE_DESCRIPTION");
        assertThat(version.get("content").get("productDataVersion").asInt()).isPositive();
        assertThat(MODEL_SERVER.findAll(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(containing("Audit this Allegro offer"))
                .withRequestBody(containing("data:image/png;base64,"))
                .withRequestBody(containing("Input and output contract")))).hasSize(1);

        HttpResponse<String> again = send("PUT", "/api/v1/offers/1728", offer, "application/json");
        assertThat(again.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(again.body()).get("unchanged").asBoolean()).isTrue();

        for (String page : List.of("/admin/offers", "/admin/offers/1728", "/admin/offers/1728?v=1")) {
            HttpResponse<String> response = send("GET", page, null, null);
            assertThat(response.statusCode()).as(page).isEqualTo(200);
            assertThat(response.body()).as(page).contains("</html>").doesNotContain("NOT_FOUND:", "INVALID_INPUT:");
        }
        assertThat(send("GET", "/admin/offers/1728", null, null).body())
                .contains("Optimization hints", "DESC_THIN", "<h1>Szkło hartowane Spigen</h1>");
    }

    /** Prompts and the models configuration (exported without secrets) import back without changes. */
    private void promptsAndModelsConfigurationTravelAsFiles() throws IOException, InterruptedException {
        HttpResponse<String> prompts = send("GET", "/api/v1/prompts:export", null, null);
        assertThat(prompts.statusCode()).isEqualTo(200);
        assertThat(prompts.body()).contains("\"format\" : \"pds-prompts\"").contains("\"default-description\"");
        JsonNode reimport = json("POST", "/api/v1/prompts:import", prompts.body());
        assertThat(reimport.get("versionsAdded").asInt()).isZero();
        assertThat(reimport.get("created").size()).isZero();

        JsonNode config = json("GET", "/api/v1/llm-config:export", null);
        assertThat(config.get("endpoints").get(0).get("name").asString()).isEqualTo("wm");
        assertThat(config.get("endpoints").get(0).has("apiKey")).isFalse();
        assertThat(config.get("models").get(0).get("remoteModelId").asString()).isEqualTo("qwen");
        assertThat(config.get("stageDefaults").get("POLISH").asString()).isEqualTo("qwen");
        JsonNode configImport = json("POST", "/api/v1/llm-config:import", config.toString());
        assertThat(configImport.get("endpointsCreated").size()).isZero();
        assertThat(configImport.get("modelsCreated").size()).isZero();
        assertThat(configImport.get("kept").toString()).contains("endpoint wm").contains("model qwen");

        assertThat(send("GET", "/admin/llm?endpoint=wm", null, null).body()).contains("Edit endpoint wm");
        assertThat(send("GET", "/admin/llm?model=qwen", null, null).body()).contains("Edit model qwen")
                .contains("value=\"qwen\"");
        for (String page : List.of("/admin/prompts", "/admin/prompts/default-description?v=1")) {
            HttpResponse<String> response = send("GET", page, null, null);
            assertThat(response.statusCode()).as(page).isEqualTo(200);
            assertThat(response.body()).as(page).contains("</html>").doesNotContain("NOT_FOUND:");
        }
        assertThat(send("GET", "/admin/products/GLASS-IP16", null, null).body()).contains("DESCRIPTION")
                .contains(">qwen<");
    }

    /** The downloaded tree imports back as it was, retired subtree included, through the real endpoints. */
    private void exportedTreeImportsBackWithItsRetiredSubtree() throws IOException, InterruptedException {
        json("POST", "/api/v1/categories/2:retire", null);
        HttpResponse<String> exported = send("GET", "/api/v1/categories:export", null, null);
        assertThat(exported.statusCode()).isEqualTo(200);
        json("POST", "/api/v1/categories/2:restore", null);
        json("POST", "/api/v1/categories/5:restore", null);
        assertThat(json("GET", "/api/v1/categories/5", null).get("retired").asBoolean()).isFalse();

        JsonNode reimport = awaitJob(json("POST", "/api/v1/categories:import", exported.body()));

        // nothing new and nothing missing from the dump; the flags came from the file itself
        assertThat(reimport.get("_links").get("result").get("href").asString())
                .contains("inserted=0").contains("retired=0");
        assertThat(json("GET", "/api/v1/categories/1", null).get("retired").asBoolean()).isFalse();
        for (String id : List.of("2", "3", "4", "5")) {
            JsonNode category = json("GET", "/api/v1/categories/" + id, null);
            assertThat(category.get("retired").asBoolean()).as("category %s", id).isTrue();
        }
        assertThat(json("GET", "/api/v1/categories/5", null).get("path").asString())
                .isEqualTo("Elektronika > Telefony > Ładowarki");
    }
}
