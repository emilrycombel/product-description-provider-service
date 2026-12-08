package pl.descgen.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pl.descgen.core.category.CategoryRecord;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.description.SectionKind;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.template.TemplateMode;
import pl.descgen.core.testing.CoreWorld;

class RestApiTest {

    private CoreWorld world;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        world = new CoreWorld().configured();
        mvc = MockMvcBuilders.standaloneSetup(
                        new ProductController(world.structuredService, world.descriptionService),
                        new AdminController(world.jobQueries, world.llmAdmin, world.promptAdmin, world.categoryAdmin,
                                world.templateAdmin),
                        new PromptController(world.promptAdmin), new LlmConfigController(world.llmAdmin))
                .setControllerAdvice(new ProblemHandler())
                .build();
    }

    private void storeGlassWithImage() {
        StructuredData base = world.storeData("GLASS-1", CoreWorld.GLASS,
                CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));
        world.structured.all.clear();
        world.structured.save(new StructuredData(base.id(), base.externalId(), 1, base.sourceBundleId(),
                base.categoryId(), base.facts(), List.of(), List.of(new ProductImage("img-1", "h", 0, 10, 10,
                        List.of(java.net.URI.create("https://cdn/1.jpg")), "image/jpeg", null)), List.of(), Map.of(),
                base.createdAt()));
    }

    @Test
    void extractionIsAcceptedAsAJob() throws Exception {
        String body = """
                {"sources": [{"supplierId": "a", "titles": ["Szkło 9H"],
                  "images": [{"url": "https://cdn.example/1.jpg"}]}],
                 "models": {"extraction": "vision"}}""";

        mvc.perform(put("/api/v1/products/P-1/structured-data").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", startsWith("/api/v1/jobs/")))
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.reused").value(false))
                .andExpect(jsonPath("$._links.job.href", startsWith("/api/v1/jobs/")));
        mvc.perform(put("/api/v1/products/P-1/structured-data").contentType(MediaType.APPLICATION_JSON)
                        .content(body.replace("9H", "10H")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("JOB_ALREADY_RUNNING"))
                .andExpect(jsonPath("$.relatedId").exists());
        mvc.perform(get("/api/v1/jobs?limit=5")).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void descriptionInAllThreeFormats() throws Exception {
        storeGlassWithImage();
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457").withSections(List.of(
                new DescriptionSection("intro", SectionKind.INTRO, null,
                        List.of(new DescriptionItem.Text("<h1>Szkło</h1>")), List.of("brand")),
                new DescriptionSection("feature.hardness", SectionKind.FEATURE, "hardness",
                        List.of(new DescriptionItem.Text("<p>9H</p>"), new DescriptionItem.Image("img-1")),
                        List.of("hardness")))));

        mvc.perform(put("/api/v1/products/GLASS-1/description?model=writer").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"polish\": false, \"templateMode\": \"none\"}"))
                .andExpect(status().isAccepted());
        world.runner.runNext();

        mvc.perform(get("/api/v1/products/GLASS-1/description"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.language").value("pl-PL"))
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.description.sections[1].items[1].imageId").value("img-1"))
                .andExpect(jsonPath("$.sectionMeta[1].sectionKey").value("feature.hardness"))
                .andExpect(jsonPath("$._links.describedby.href")
                        .value("/api/v1/products/GLASS-1/structured-data/versions/1"))
                .andExpect(jsonPath("$._links.alternate[0].name").value("allegro"));
        mvc.perform(get("/api/v1/products/GLASS-1/description?format=allegro"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MISSING_GALLERY_URL"));
        mvc.perform(get("/api/v1/products/GLASS-1/description/versions/1?format=html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("src=\"https://cdn/1.jpg\"")));

        mvc.perform(put("/api/v1/products/GLASS-1/images/img-1/gallery-url").contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\": \"https://a.allegroimg.com/1.jpg\"}")).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/products/GLASS-1/description?format=allegro"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sections[1].items[1].url").value("https://a.allegroimg.com/1.jpg"))
                .andExpect(jsonPath("$.sections[1].items[1].imageId").doesNotExist());
        mvc.perform(get("/api/v1/products/GLASS-1/description?format=pdf")).andExpect(status().isBadRequest());
    }

    @Test
    void structuredDataReadsPatchesAndCategory() throws Exception {
        storeGlassWithImage();

        mvc.perform(get("/api/v1/products/GLASS-1/structured-data"))
                .andExpect(jsonPath("$.categoryId").value("3"))
                .andExpect(jsonPath("$.images[0].id").value("img-1"))
                .andExpect(jsonPath("$.facts[0].key").exists());
        mvc.perform(patch("/api/v1/products/GLASS-1/structured-data").contentType("application/merge-patch+json")
                        .content("{\"color\": [\"biały\"], \"series\": null}"))
                .andExpect(jsonPath("$.version").value(2));
        mvc.perform(put("/api/v1/products/GLASS-1/category").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\": \"4\"}"))
                .andExpect(jsonPath("$.version").value(3))
                .andExpect(jsonPath("$.categoryId").value("4"));
        mvc.perform(get("/api/v1/products/GLASS-1/structured-data/versions/1"))
                .andExpect(jsonPath("$.version").value(1));
        mvc.perform(get("/api/v1/products/NOPE/structured-data"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get("/api/v1/products/bad id/structured-data")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/products/GLASS-1/category").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
    }

    /** Version 2 puts a new photo first, so the v1 image (sha "h") becomes img-2. */
    private void saveReorderedVersion2() {
        StructuredData v1 = world.structured.findVersion(ExternalId.of("GLASS-1"), 1).orElseThrow();
        world.structured.save(new StructuredData(java.util.UUID.randomUUID(), v1.externalId(), 2,
                v1.sourceBundleId(), v1.categoryId(), v1.facts(), List.of(), List.of(
                        new ProductImage("img-1", "new", 0, 10, 10, List.of(), "image/jpeg", null),
                        new ProductImage("img-2", "h", 0, 10, 10, List.of(), "image/jpeg", null)),
                List.of(), Map.of(), v1.createdAt()));
    }

    @Test
    void olderStructuredDataVersionsMatchGalleryUrlsByImageContent() throws Exception {
        storeGlassWithImage();
        saveReorderedVersion2();
        world.galleries.set(ExternalId.of("GLASS-1"), "img-2", "https://a.allegroimg.com/h.jpg");

        mvc.perform(get("/api/v1/products/GLASS-1/structured-data/versions/1"))
                .andExpect(jsonPath("$.images[0].id").value("img-1"))
                .andExpect(jsonPath("$.images[0].galleryUrl").value("https://a.allegroimg.com/h.jpg"));
        mvc.perform(get("/api/v1/products/GLASS-1/structured-data"))
                .andExpect(jsonPath("$.images[0].galleryUrl").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void olderDescriptionsRenderTheirOwnImagesAfterAReorder() throws Exception {
        storeGlassWithImage();
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457").withSections(List.of(
                new DescriptionSection("feature.hardness", SectionKind.FEATURE, "hardness",
                        List.of(new DescriptionItem.Text("<p>9H</p>"), new DescriptionItem.Image("img-1")),
                        List.of("hardness")))));
        mvc.perform(put("/api/v1/products/GLASS-1/description").contentType(MediaType.APPLICATION_JSON)
                .content("{\"polish\": false, \"templateMode\": \"none\"}")).andExpect(status().isAccepted());
        world.runner.runNext();
        saveReorderedVersion2();
        world.galleries.set(ExternalId.of("GLASS-1"), "img-1", "https://a.allegroimg.com/new.jpg");
        world.galleries.set(ExternalId.of("GLASS-1"), "img-2", "https://a.allegroimg.com/h.jpg");

        // the description was written from v1, whose img-1 is the photo now stored as img-2
        mvc.perform(get("/api/v1/products/GLASS-1/description?format=allegro"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sections[0].items[1].url").value("https://a.allegroimg.com/h.jpg"));
    }

    @Test
    void llmAdministration() throws Exception {
        mvc.perform(put("/api/v1/llm-endpoints/litellm").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\": \"litellm\", \"apiKey\": \"sk-1\", \"maxConcurrency\": 3}"))
                .andExpect(jsonPath("$.baseUrl").value("http://localhost:4000/v1"))
                .andExpect(jsonPath("$.hasApiKey").value(true))
                .andExpect(jsonPath("$.apiKey").doesNotExist());
        mvc.perform(get("/api/v1/llm-endpoints")).andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/v1/llm-endpoints/litellm/remote-models")).andExpect(jsonPath("$[0]").value("model-a"));
        mvc.perform(put("/api/v1/llm-models/gpt").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"endpoint\": \"litellm\", \"remoteModelId\": \"gpt-main\", "
                                + "\"capabilities\": [\"json_schema\", \"VISION\"]}"))
                .andExpect(jsonPath("$.capabilities", hasSize(2)));
        mvc.perform(post("/api/v1/llm-models/gpt:test")).andExpect(jsonPath("$.ok").value(true));
        mvc.perform(put("/api/v1/llm-defaults/vision").contentType(MediaType.APPLICATION_JSON)
                .content("{\"model\": \"gpt\"}")).andExpect(jsonPath("$.VISION").value("gpt"));
        mvc.perform(put("/api/v1/llm-defaults/nonsense").contentType(MediaType.APPLICATION_JSON)
                .content("{\"model\": \"gpt\"}")).andExpect(status().isBadRequest());
        mvc.perform(delete("/api/v1/llm-models/gpt")).andExpect(status().isConflict());
        mvc.perform(delete("/api/v1/llm-defaults/vision")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/llm-models/gpt")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/llm-endpoints/litellm")).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/llm-models/gpt")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/llm-models")).andExpect(jsonPath("$", hasSize(3)));
        mvc.perform(get("/api/v1/llm-endpoints/lmstudio")).andExpect(jsonPath("$.provider").value("LM_STUDIO"));
        mvc.perform(get("/api/v1/llm-defaults")).andExpect(jsonPath("$.DESCRIPTION").value("writer"));
    }

    @Test
    void promptsCategoriesAndTemplates() throws Exception {
        mvc.perform(post("/api/v1/prompts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"phones\", \"stage\": \"description\", \"body\": \"v1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.label").value("phones@1"));
        mvc.perform(post("/api/v1/prompts/phones/versions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\": \"v2\"}")).andExpect(jsonPath("$.version").value(2));
        mvc.perform(put("/api/v1/categories/2/prompt").contentType(MediaType.APPLICATION_JSON)
                .content("{\"prompt\": \"phones\"}")).andExpect(jsonPath("$.inheritedFrom").value("2"));
        mvc.perform(get("/api/v1/categories/3/effective-prompt"))
                .andExpect(jsonPath("$.prompt").value("phones@2"))
                .andExpect(jsonPath("$.walked", hasSize(2)));
        mvc.perform(get("/api/v1/prompts/phones/versions")).andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/v1/prompts/phones/versions/1")).andExpect(jsonPath("$.body").value("v1"));
        // a default per stage, plus the one created above
        mvc.perform(get("/api/v1/prompts")).andExpect(jsonPath("$", hasSize(LlmStage.values().length + 1)));
        mvc.perform(post("/api/v1/prompts/phones:make-default")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/categories/2/prompt")).andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/categories/3")).andExpect(jsonPath("$.path", containsString("Szkła")));
        mvc.perform(put("/api/v1/categories/3/variant-keys").contentType(MediaType.APPLICATION_JSON)
                .content("{\"keys\": [\"color\"]}")).andExpect(jsonPath("$.own[0]").value("color"));
        mvc.perform(get("/api/v1/categories/3/variant-keys")).andExpect(jsonPath("$.effective[0]").value("color"));
        mvc.perform(delete("/api/v1/categories/3/variant-keys")).andExpect(status().isNoContent());

        world.dumpReader.records = List.of(new CategoryRecord("1", null, "Elektronika", false));
        mvc.perform(post("/api/v1/categories:import").contentType(MediaType.APPLICATION_JSON).content("[]"))
                .andExpect(status().isAccepted());
        mvc.perform(multipart("/api/v1/categories:import")
                        .file(new MockMultipartFile("file", "dump.json", "application/json",
                                "[]".getBytes(java.nio.charset.StandardCharsets.UTF_8))))
                .andExpect(status().isConflict());

        mvc.perform(get("/api/v1/templates")).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/v1/templates/00000000-0000-0000-0000-000000000000")).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/templates/00000000-0000-0000-0000-000000000000:retire"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/jobs/not-a-uuid")).andExpect(status().isBadRequest());
    }

    @Test
    void problemStatusesFollowTheDomain() {
        org.assertj.core.api.Assertions.assertThat(ProblemHandler.statusOf(
                new pl.descgen.core.llm.ModelConfigurationException("NO_MODEL_CONFIGURED", "x"))
                        .value()).isEqualTo(422);
        org.assertj.core.api.Assertions.assertThat(ProblemHandler.statusOf(
                new pl.descgen.core.common.InvalidInputException("INVALID_INPUT", "x")).value()).isEqualTo(400);
        org.assertj.core.api.Assertions.assertThat(ExternalId.of("x").value()).isEqualTo("x");
    }

    @Test
    void versionHistoriesCountEveryVersion() throws Exception {
        world.storeData("P", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));
        mvc.perform(get("/api/v1/products/P/description/versions")).andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(0));
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
        world.descriptionService.submit(ExternalId.of("P"), new JobRequest.GenerateDescription(null, "pl-PL",
                ModelSelection.NONE, false, TemplateMode.NONE));
        world.runner.runNext();
        world.structuredService.setCategory(ExternalId.of("P"), CoreWorld.CASES);

        mvc.perform(get("/api/v1/products/P/structured-data/versions")).andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.versions[0].version").value(2))
                .andExpect(jsonPath("$.versions[0].categoryId").value("4"))
                .andExpect(jsonPath("$.versions[1]._links.self.href")
                        .value("/api/v1/products/P/structured-data/versions/1"));
        mvc.perform(get("/api/v1/products/P/description/versions")).andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.versions[0].structuredDataVersion").value(1))
                .andExpect(jsonPath("$.versions[0]._links.self.href")
                        .value("/api/v1/products/P/description/versions/1"));
        mvc.perform(get("/api/v1/products/P/description/versions/1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.versionCount").value(1))
                .andExpect(jsonPath("$._links.versions.href").value("/api/v1/products/P/description/versions"));
        mvc.perform(get("/api/v1/products/NONE/structured-data/versions")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/products/NONE/description/versions")).andExpect(status().isNotFound());
    }

    @Test
    void categoriesCanBeBrowsedEditedAndExported() throws Exception {
        mvc.perform(get("/api/v1/categories")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("1")).andExpect(jsonPath("$[0].children").value(1));
        mvc.perform(get("/api/v1/categories").param("parent", "2")).andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/v1/categories").param("q", "etui")).andExpect(jsonPath("$[0].id").value("4"));
        mvc.perform(get("/api/v1/categories").param("parent", " ").param("q", " "))
                .andExpect(jsonPath("$[0].id").value("1"));

        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\": \"330001\", \"parentId\": \"3\", \"name\": \"Szkła na aparat\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/categories/330001"))
                .andExpect(jsonPath("$.leaf").value(true));
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\": \"9\", \"parentId\": \"\", \"name\": \"Dom\", \"leaf\": false}"))
                .andExpect(jsonPath("$.parentId").doesNotExist()).andExpect(jsonPath("$.leaf").value(false));
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\": \"10\", \"name\": \"Ogród\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\": \"9\", \"name\": \"Dom\"}"))
                .andExpect(status().isConflict());

        mvc.perform(patch("/api/v1/categories/2").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Telefony\"}"))
                .andExpect(jsonPath("$.path").value("Elektronika > Telefony"))
                .andExpect(jsonPath("$.leaf").value(false));
        mvc.perform(patch("/api/v1/categories/4").contentType(MediaType.APPLICATION_JSON).content("{\"leaf\": false}"))
                .andExpect(jsonPath("$.name").value("Etui")).andExpect(jsonPath("$.leaf").value(false));
        mvc.perform(post("/api/v1/categories/2:retire")).andExpect(jsonPath("$.retired").value(true));
        mvc.perform(post("/api/v1/categories/2:restore")).andExpect(jsonPath("$.retired").value(false));

        mvc.perform(get("/api/v1/categories:export")).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("categories.json")))
                .andExpect(jsonPath("$[0].parent").doesNotExist())
                .andExpect(jsonPath("$[?(@.id == '3')].parent.id").value("2"));
    }

    @Test
    void stageDefaultsCanBeSavedTogether() throws Exception {
        mvc.perform(put("/api/v1/llm-defaults").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"DESCRIPTION\": \"vision\", \"POLISH\": null, \"VISION\": \"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.DESCRIPTION").value("vision"))
                .andExpect(jsonPath("$.POLISH").doesNotExist());
        mvc.perform(put("/api/v1/llm-defaults").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"VISION\": \"polisher\", \"EXTRACTION\": \"writer\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/llm-defaults").contentType(MediaType.APPLICATION_JSON).content("{\"NOPE\": \"x\"}"))
                .andExpect(status().isBadRequest());
        org.assertj.core.api.Assertions.assertThat(world.llmAdmin.stageDefaults())
                .containsEntry(pl.descgen.core.llm.LlmStage.EXTRACTION, "vision");
    }

    @Test
    void promptsCanBeExportedAndImported() throws Exception {
        mvc.perform(get("/api/v1/prompts:export")).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("prompts.json")));
        org.assertj.core.api.Assertions.assertThat(world.promptFiles.written).isNotEmpty();

        world.promptFiles.toRead.add(new pl.descgen.core.prompt.PromptBundle("imported",
                pl.descgen.core.llm.LlmStage.DESCRIPTION, false,
                List.of(new pl.descgen.core.prompt.PromptBundle.Version(1, "text", null)),
                List.of(CoreWorld.GLASS, pl.descgen.core.category.CategoryId.of("gone"))));
        mvc.perform(post("/api/v1/prompts:import").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created[0]").value("imported"))
                .andExpect(jsonPath("$.versionsAdded").value(1))
                .andExpect(jsonPath("$.assignments").value(1))
                .andExpect(jsonPath("$.skippedCategories[0]").value("gone"));
        byte[] file = "{}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        mvc.perform(multipart("/api/v1/prompts:import").file("file", file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").isEmpty())
                .andExpect(jsonPath("$.versionsAdded").value(0));
    }

    @Test
    void modelsConfigurationTravelsAsAFile() throws Exception {
        mvc.perform(get("/api/v1/llm-config:export")).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("models-config.json")));
        org.assertj.core.api.Assertions.assertThat(world.llmConfigFiles.written).isNotNull();

        world.llmConfigFiles.toRead = new pl.descgen.core.llm.LlmConfiguration(List.of(),
                List.of(new pl.descgen.core.llm.LlmModel("extra", "lmstudio", "extra-model",
                        pl.descgen.core.llm.ModelParameters.DEFAULT, java.util.Set.of(), 0)),
                Map.of(pl.descgen.core.llm.LlmStage.CATEGORY, "extra",
                        pl.descgen.core.llm.LlmStage.EXTRACTION, "extra"));
        mvc.perform(post("/api/v1/llm-config:import").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelsCreated[0]").value("extra"))
                .andExpect(jsonPath("$.defaultsSet.CATEGORY").value("extra"))
                .andExpect(jsonPath("$.kept[0]").value("default EXTRACTION (vision)"))
                .andExpect(jsonPath("$.secretsToEnter").isEmpty());
        byte[] file = "{}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        mvc.perform(multipart("/api/v1/llm-config:import").file("file", file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelsCreated").isEmpty())
                .andExpect(jsonPath("$.kept[0]").value("model extra"));
    }
}
