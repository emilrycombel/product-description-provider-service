package pl.descgen.rest;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pl.descgen.core.testing.CoreWorld;

class OfferApiTest {

    private static final String PNG = Base64.getEncoder().encodeToString("png".getBytes(StandardCharsets.UTF_8));
    private static final String OFFER = """
            {"name": "Szkło hartowane do iPhone 16 Pro",
             "description": {"sections": [{"items": [{"type": "TEXT", "content": "<p>Opis</p>"}]}]},
             "images": [{"url": "https://a.allegroimg.com/original/1.jpg"},
                        {"base64": "%s", "mediaType": "image/png"}],
             "category": {"id": "10532"},
             "parameters": {"z": 1, "a": [{"y": 2, "b": 3}]},
             "keywordEvidence": [{"phrase": "szkło iphone 16 pro"}],
             "performance": {"views": 10},
             "gpsr": {"manufacturer": "Spigen"},
             "productId": " ",
             "models": {"offer_audit": "vision"}}""".formatted(PNG);

    private CoreWorld world;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        world = new CoreWorld().configured();
        mvc = MockMvcBuilders.standaloneSetup(new OfferController(world.offerService))
                .setControllerAdvice(new ProblemHandler())
                .build();
    }

    private void drain() {
        while (world.runner.runNext()) {
            // run every queued step
        }
    }

    @Test
    void anOfferIsAcceptedAuditedAndNotAnalysedTwiceUnlessForced() throws Exception {
        mvc.perform(put("/api/v1/offers/1728").contentType(MediaType.APPLICATION_JSON).content(OFFER))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", startsWith("/api/v1/jobs/")))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.unchanged").value(false))
                .andExpect(jsonPath("$._links.version.href").value("/api/v1/offers/1728/versions/1"))
                .andExpect(jsonPath("$._links.job.href").exists());
        drain();

        mvc.perform(get("/api/v1/offers/1728"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.content.title").value("Szkło hartowane do iPhone 16 Pro"))
                .andExpect(jsonPath("$.content.category").value("10532"))
                .andExpect(jsonPath("$.content.parameters.a[0].b").value(3))
                .andExpect(jsonPath("$.content.description.sections[0].items[0].content").value("<p>Opis</p>"))
                .andExpect(jsonPath("$.content.images[0].url").value("https://a.allegroimg.com/original/1.jpg"))
                .andExpect(jsonPath("$.content.images[1].href").value("/api/v1/offers/1728/versions/1/images/1"))
                .andExpect(jsonPath("$.content.productId").isEmpty())
                .andExpect(jsonPath("$.models.OFFER_AUDIT").value("vision"))
                .andExpect(jsonPath("$.audit.model").value("vision"))
                .andExpect(jsonPath("$.audit.qualityScore").value(74))
                .andExpect(jsonPath("$.audit.result.quality_score").value(74))
                .andExpect(jsonPath("$.optimization.proposedTitle").value("Szkło hartowane Spigen do iPhone 16 Pro"))
                .andExpect(jsonPath("$._links.auditJob.href").exists())
                .andExpect(jsonPath("$._links.optimizationJob.href").exists());
        mvc.perform(get("/api/v1/offers/1728/versions/1/images/1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes("png".getBytes(StandardCharsets.UTF_8)));

        // the same offer with its JSON keys in another order is the same content
        String reordered = OFFER.replace("{\"z\": 1, \"a\": [{\"y\": 2, \"b\": 3}]}",
                "{\"a\": [{\"b\": 3, \"y\": 2}], \"z\": 1}");
        mvc.perform(put("/api/v1/offers/1728").contentType(MediaType.APPLICATION_JSON).content(reordered))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unchanged").value(true))
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$._links.job").doesNotExist());
        mvc.perform(put("/api/v1/offers/1728?force=true").contentType(MediaType.APPLICATION_JSON).content(OFFER))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.version").value(2));
        mvc.perform(put("/api/v1/offers/1728").contentType(MediaType.APPLICATION_JSON).content(OFFER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$._links.job").exists());
        mvc.perform(post("/api/v1/offers/1728:reanalyse"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OFFER_ANALYSIS_RUNNING"));
        drain();
        mvc.perform(post("/api/v1/offers/1728:reanalyse").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"models\": {\"OFFER_OPTIMIZATION\": \"vision\"}}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.version").value(3));
        drain();
        mvc.perform(post("/api/v1/offers/1728:reanalyse")).andExpect(status().isAccepted());

        mvc.perform(get("/api/v1/offers/1728/versions"))
                .andExpect(jsonPath("$.offerId").value("1728"))
                .andExpect(jsonPath("$.versions[0].version").value(4))
                .andExpect(jsonPath("$.versions[1].forced").value(true))
                .andExpect(jsonPath("$.versions[1].qualityScore").value(74))
                .andExpect(jsonPath("$.versions[1].optimizationAction").value("IMPROVE_TITLE"));
        mvc.perform(get("/api/v1/offers/1728/versions/3"))
                .andExpect(jsonPath("$.optimization.model").value("vision"));
        mvc.perform(get("/api/v1/offers?limit=0"))
                .andExpect(jsonPath("$.offers[0].offerId").value("1728"))
                .andExpect(jsonPath("$.offers[0].status").value("QUEUED"))
                .andExpect(jsonPath("$.offers[0].qualityScore").isEmpty());
    }

    @Test
    void refusesWhatIsNotAnOffer() throws Exception {
        for (String bad : new String[] {
            "{\"description\": {\"sections\": []}}",
            "{\"title\": \"Szkło hartowane\", \"description\": {\"items\": []}}",
            "{\"title\": \"Szkło hartowane\", \"description\": \"<p>x</p>\"}",
            "{\"title\": \"Szkło hartowane\", \"description\": {\"sections\": []}, \"category\": [1]}",
            "{\"title\": \"Szkło hartowane\", \"description\": {\"sections\": []}, \"images\": [{\"url\": \"a b\"}]}",
            "{\"title\": \"Szkło hartowane\", \"description\": {\"sections\": []}, \"models\": {\"NOPE\": \"x\"}}"}) {
            mvc.perform(put("/api/v1/offers/1728").contentType(MediaType.APPLICATION_JSON).content(bad))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(put("/api/v1/offers/1728").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Szkło hartowane do iPhone\", \"description\": {\"sections\": []}, "
                                + "\"category\": 10532, \"productId\": \"NOPE\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/offers/1728")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/offers/1728/versions")).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/offers/1728:reanalyse")).andExpect(status().isNotFound());
    }

    @Test
    void acceptsNumericAndMissingCategories() throws Exception {
        mvc.perform(put("/api/v1/offers/1").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Szkło hartowane do iPhone\", \"description\": {\"sections\": []}, "
                                + "\"category\": 10532, \"force\": true}"))
                .andExpect(status().isAccepted());
        mvc.perform(put("/api/v1/offers/2").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Szkło hartowane do iPhone\", \"description\": {\"sections\": []}, "
                                + "\"category\": {\"name\": \"x\"}, \"keywordEvidence\": null}"))
                .andExpect(status().isAccepted());
        mvc.perform(get("/api/v1/offers/1")).andExpect(jsonPath("$.content.category").value("10532"));
        mvc.perform(get("/api/v1/offers/2")).andExpect(jsonPath("$.content.category").isEmpty())
                .andExpect(jsonPath("$.audit").isEmpty())
                .andExpect(jsonPath("$.error").isEmpty());
    }
}
