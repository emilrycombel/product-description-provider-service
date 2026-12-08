package pl.descgen.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.RawJson;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.testing.CoreWorld;

class OfferUiControllerTest {

    private static final String AUDIT = """
            {"quality_score": 62, "confidence": "MEDIUM", "factual_status": "NEEDS_VERIFICATION",
             "title_subscores": {"identification": 24, "rules": 10}, "description_subscores": "n/a",
             "title_feedback": "Brakuje modelu.", "gallery_feedback": {"note": "partial"},
             "issues": [{"code": "TITLE_MODEL", "severity": "HIGH", "verification": "CONFIRMED", "field": "title",
                         "evidence": "brak 16 Pro", "recommendation": "Dodaj model"}, "loose text"],
             "images": [{"position": 0, "inspection_status": "INSPECTED", "image_score": 71,
                         "issues": ["ciemne"], "editing_brief": null}],
             "title_improvement_brief": ["Dodaj model"], "gallery_improvement_brief": "Jaśniejsze zdjęcie",
             "keyword_observations": null}""";
    private static final String OPTIMIZATION = """
            {"action": "MULTIPLE_IMPROVEMENTS", "keyword_evidence_status": "UNAVAILABLE",
             "title_experiment_required": true,
             "title_candidates": [{"candidate": "Szkło hartowane Spigen do iPhone 16 Pro", "char_count": 38,
                                   "search_fit_score": 70, "evidence_level": "HEURISTIC"}],
             "description_change_summary": "Dodano sekcję montażu.",
             "image_actions": [{"position": 0, "action": "EDIT_EXISTING", "reason": "ciemne"}],
             "manual_checks": ["Sprawdź EAN"], "validation_warnings": []}""";

    private CoreWorld world;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        world = new CoreWorld().configured();
        world.llm.offerAudit = new OfferAudit(new RawJson(AUDIT), 62, 70, 58, null, "NEEDS_IMPROVEMENT",
                "MULTIPLE_IMPROVEMENTS", "TEXT_ONLY");
        world.llm.offerOptimization = new OfferOptimization(new RawJson(OPTIMIZATION), "MULTIPLE_IMPROVEMENTS",
                "Szkło hartowane Spigen do iPhone 16 Pro", List.of(new OfferOptimization.Section(List.of(
                        new OfferOptimization.Item("TEXT", "<h1>Szkło</h1><p>Opis</p>"),
                        new OfferOptimization.Item("TEXT", "<script>x</script>")))));
        mvc = MockMvcBuilders.standaloneSetup(new OfferUiController(world.offerService, world.llmAdmin)).build();
    }

    private void drain() {
        while (world.runner.runNext()) {
            // run every queued step
        }
    }

    @Test
    void anOfferIsSentFollowedAndAnalysedAgain() throws Exception {
        mvc.perform(get("/admin/offers")).andExpect(view().name("admin/offers"))
                .andExpect(model().attribute("auditDefault", "writer (the DESCRIPTION default)"))
                .andExpect(model().attributeExists("offers", "modelNames"));

        mvc.perform(multipart("/admin/offers")
                        .file(new MockMultipartFile("files", "a.png", "image/png", new byte[] {1, 2}))
                        .file(new MockMultipartFile("files", "empty.png", "image/png", new byte[0]))
                        .param("offerId", " 1728 ").param("title", "Szkło hartowane do iPhone 16 Pro")
                        .param("description", "<p>Stary opis</p>")
                        .param("imageUrls", "https://a.allegroimg.com/1.jpg\n\n  https://a.allegroimg.com/2.jpg ")
                        .param("productId", "").param("parameters", "{\"b\": 1, \"a\": 2}")
                        .param("auditModel", "vision").param("optimizationModel", " "))
                .andExpect(redirectedUrl("/admin/offers/1728?v=1"))
                .andExpect(flash().attribute("message", "Version 1 stored; the audit is queued"));
        assertThat(world.offerService.latest(pl.descgen.core.common.ExternalId.of("1728")).version().content()
                .images()).hasSize(3);

        mvc.perform(get("/admin/offers/1728")).andExpect(view().name("admin/offer"))
                .andExpect(model().attributeExists("view", "versions", "currentSections"))
                .andExpect(model().attributeDoesNotExist("audit", "optimization"));
        drain();

        MvcResult page = mvc.perform(get("/admin/offers/1728").param("v", "1"))
                .andExpect(model().attributeExists("audit", "auditJson", "optimization", "optimizationJson",
                        "proposedSections"))
                .andReturn();
        OfferPage.Audit audit = (OfferPage.Audit) page.getModelAndView().getModel().get("audit");
        assertThat(audit.statuses()).containsEntry("confidence", "MEDIUM").doesNotContainKey("gpsr_status");
        assertThat(audit.titleSubscores()).containsEntry("identification", "24");
        assertThat(audit.descriptionSubscores()).isEmpty();
        assertThat(audit.feedback()).containsEntry("gallery_feedback", "{\"note\":\"partial\"}");
        assertThat(audit.issues()).hasSize(2);
        assertThat(audit.issues().get(1)).containsEntry("severity", "loose text");
        assertThat(audit.images().getFirst()).containsEntry("issues", "[\"ciemne\"]")
                .doesNotContainKey("editing_brief");
        assertThat(audit.briefs().get("Gallery")).containsExactly("Jaśniejsze zdjęcie");
        assertThat(audit.briefs().get("Keyword observations")).isEmpty();
        OfferPage.Optimization optimization = (OfferPage.Optimization) page.getModelAndView().getModel()
                .get("optimization");
        assertThat(optimization.statuses()).containsEntry("title_experiment_required", "true");
        assertThat(optimization.titleCandidates().getFirst()).containsEntry("char_count", "38");
        assertThat(optimization.changeSummary()).isEqualTo("Dodano sekcję montażu.");
        assertThat(optimization.lists().get("Manual checks")).containsExactly("Sprawdź EAN");
        @SuppressWarnings("unchecked")
        List<List<UiOffers.Item>> proposed = (List<List<UiOffers.Item>>) page.getModelAndView().getModel()
                .get("proposedSections");
        assertThat(proposed.getFirst()).extracting(UiOffers.Item::safe).containsExactly(true, false);

        mvc.perform(multipart("/admin/offers")
                        .file(new MockMultipartFile("files", "a.png", "image/png", new byte[] {1, 2}))
                        .param("offerId", "1728").param("title", "Szkło hartowane do iPhone 16 Pro")
                        .param("description", "<p>Stary opis</p>")
                        .param("imageUrls", "https://a.allegroimg.com/1.jpg\nhttps://a.allegroimg.com/2.jpg")
                        .param("parameters", "{\"a\": 2, \"b\": 1}"))
                .andExpect(redirectedUrl("/admin/offers/1728?v=1"))
                .andExpect(flash().attribute("message",
                        "Nothing changed since version 1; tick Force to analyse it again"));
        mvc.perform(post("/admin/offers/1728/reanalyse").param("auditModel", "writer"))
                .andExpect(redirectedUrl("/admin/offers/1728?v=2"))
                .andExpect(flash().attribute("message", "Version 2 stored with the same content; the audit is queued"));
        assertThat(world.offerService.latest(pl.descgen.core.common.ExternalId.of("1728")).version().models()
                .requestedFor(LlmStage.OFFER_AUDIT)).contains("writer");
        mvc.perform(post("/admin/offers/1728/reanalyse")).andExpect(view().name("admin/error"));
        mvc.perform(get("/admin/offers/nope")).andExpect(view().name("admin/error"));
    }

    @Test
    void theFormChecksItsFields() {
        assertThat(UiOffers.description(null).json()).isEqualTo("{\"sections\":[]}");
        assertThat(UiOffers.description(" {\"sections\": [], \"b\": 1} ").json())
                .isEqualTo("{\"b\":1,\"sections\":[]}");
        assertThat(UiOffers.sections(UiOffers.description("<p>x</p>"))).hasSize(1);
        assertThat(UiOffers.sections(new RawJson("{\"sections\":[{\"items\":[{\"type\":\"IMAGE\",\"url\":\"u\"}]}]}"))
                .getFirst().getFirst().content()).isEqualTo("u");
        assertThatThrownBy(() -> UiOffers.description("{\"items\": []}")).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> UiOffers.description("{oops")).isInstanceOf(InvalidInputException.class);
        OfferUiController.OfferForm noTitle = new OfferUiController.OfferForm("1", " ", null, null, null, null, null,
                null, null, null, null);
        assertThatThrownBy(() -> UiOffers.submission(noTitle, List.of())).isInstanceOf(InvalidInputException.class);
        OfferUiController.OfferForm badUrl = new OfferUiController.OfferForm("1", "Szkło", null, "a b", null, null,
                null, null, null, null, true);
        assertThatThrownBy(() -> UiOffers.submission(badUrl, List.of())).isInstanceOf(InvalidInputException.class);
        OfferUiController.OfferForm noId = new OfferUiController.OfferForm(null, "Szkło", null, null, null, null,
                null, null, null, null, null);
        assertThatThrownBy(() -> UiOffers.submission(noId, List.of())).isInstanceOf(InvalidInputException.class);
        assertThat(UiOffers.models(null, "gpt").requested()).containsOnlyKeys(LlmStage.OFFER_OPTIMIZATION);
        assertThat(OfferPage.text(null)).isEmpty();
    }
}
