package pl.descgen.ui;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.net.URI;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.llm.LlmConfiguration;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.prompt.PromptBundle;
import pl.descgen.core.prompt.PromptVersion;
import pl.descgen.core.template.TemplateMode;
import pl.descgen.core.testing.CoreWorld;

class AdminUiControllerTest {

    private CoreWorld world;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        world = new CoreWorld().configured();
        mvc = MockMvcBuilders.standaloneSetup(new AdminUiController(world.llmAdmin, world.promptAdmin,
                world.categoryAdmin, world.structuredService, world.descriptionService, world.templateAdmin,
                world.jobQueries)).build();
    }

    @Test
    void pagesRender() throws Exception {
        mvc.perform(get("/admin")).andExpect(view().name("admin/home")).andExpect(model().attributeExists("jobs"));
        mvc.perform(get("/admin/llm")).andExpect(view().name("admin/llm"))
                .andExpect(model().attributeExists("endpoints", "models", "defaults"));
        mvc.perform(get("/admin/prompts")).andExpect(view().name("admin/prompts"));
        mvc.perform(get("/admin/prompts/default-description")).andExpect(model().attributeExists("versions"));
        mvc.perform(get("/admin/categories?id=3")).andExpect(model().attributeExists("category", "effective"));
        mvc.perform(get("/admin/categories")).andExpect(model().attributeDoesNotExist("category"));
        mvc.perform(get("/admin/products")).andExpect(view().name("admin/product-search"));
        mvc.perform(get("/admin/products?externalId=P")).andExpect(redirectedUrl("/admin/products/P"));
        mvc.perform(get("/admin/jobs")).andExpect(view().name("admin/jobs"));
    }

    @Test
    void llmForms() throws Exception {
        mvc.perform(post("/admin/llm/endpoints").param("name", "lite").param("provider", "LITELLM"))
                .andExpect(redirectedUrl("/admin/llm")).andExpect(flash().attributeExists("message"));
        mvc.perform(post("/admin/llm/models").param("name", "m").param("endpoint", "lite")
                .param("remoteModelId", "gpt").param("capabilities", "VISION", "JSON_SCHEMA"))
                .andExpect(redirectedUrl("/admin/llm"));
        mvc.perform(post("/admin/llm/defaults").param("VISION", "m").param("CATEGORY", "m"))
                .andExpect(redirectedUrl("/admin/llm"));
        Assertions.assertThat(world.llmAdmin.stageDefaults()).containsEntry(LlmStage.VISION, "m")
                .containsEntry(LlmStage.CATEGORY, "m").containsEntry(LlmStage.DESCRIPTION, "writer");
        mvc.perform(post("/admin/llm/models/m/test")).andExpect(view().name("admin/fragments :: probe"));
        mvc.perform(get("/admin/llm/endpoints/lite/remote-models"))
                .andExpect(model().attribute("remoteModels", List.of("model-a", "model-b")));
        mvc.perform(post("/admin/llm/models/m/delete")).andExpect(view().name("admin/error"));
        mvc.perform(post("/admin/llm/defaults").param("VISION", "").param("CATEGORY", "").param("unrelated", "x"));
        mvc.perform(post("/admin/llm/models/m/delete")).andExpect(redirectedUrl("/admin/llm"));
        mvc.perform(post("/admin/llm/endpoints/lite/delete")).andExpect(redirectedUrl("/admin/llm"));
        Assertions.assertThat(world.llmAdmin.stageDefaults()).doesNotContainKey(LlmStage.VISION);
    }

    @Test
    void promptAndCategoryForms() throws Exception {
        mvc.perform(post("/admin/prompts").param("name", "phones").param("stage", "DESCRIPTION").param("body", "v1"))
                .andExpect(redirectedUrl("/admin/prompts/phones"));
        mvc.perform(post("/admin/prompts/phones/versions").param("body", "v2"))
                .andExpect(redirectedUrl("/admin/prompts/phones"));
        mvc.perform(post("/admin/prompts/phones/default")).andExpect(redirectedUrl("/admin/prompts"));
        mvc.perform(post("/admin/categories/2/prompt").param("prompt", "phones"))
                .andExpect(redirectedUrl("/admin/categories?id=2"));
        mvc.perform(post("/admin/categories/2/prompt").param("prompt", ""));
        mvc.perform(post("/admin/categories/3/variant-keys").param("keys", "color, ean"))
                .andExpect(redirectedUrl("/admin/categories?id=3"));
        mvc.perform(post("/admin/categories/3/variant-keys").param("keys", " "));
        mvc.perform(multipart("/admin/categories/import")
                .file(new MockMultipartFile("file", "d.json", "application/json",
                        "[]".getBytes(java.nio.charset.StandardCharsets.UTF_8))))
                .andExpect(redirectedUrl("/admin/categories"));
        Assertions.assertThat(world.prompts.findAssigned(CoreWorld.PHONES)).isEmpty();
        Assertions.assertThat(world.categories.findVariantKeys(CoreWorld.GLASS)).isEmpty();
    }

    @Test
    void productPageWithAndWithoutDescription() throws Exception {
        world.storeData("P", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));

        mvc.perform(get("/admin/products/P")).andExpect(view().name("admin/product"))
                .andExpect(model().attribute("description", (Object) null));

        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
        world.descriptionService.submit(ExternalId.of("P"), new JobRequest.GenerateDescription(null, "pl-PL",
                ModelSelection.NONE, false, TemplateMode.NONE));
        world.runner.runNext();
        mvc.perform(get("/admin/products/P")).andExpect(model().attributeExists("description", "preview"));
        mvc.perform(post("/admin/products/P/category").param("categoryId", "4"))
                .andExpect(redirectedUrl("/admin/products/P"));
        mvc.perform(post("/admin/products/P/images/img-1/gallery-url").param("url", "https://x/y.jpg"))
                .andExpect(view().name("admin/error"));
        mvc.perform(get("/admin/products/NOPE")).andExpect(view().name("admin/error"));
    }

    @Test
    void endpointAndModelFormsFillDefaults() throws Exception {
        mvc.perform(post("/admin/llm/endpoints").param("name", "custom").param("provider", "OPENAI_COMPATIBLE")
                .param("baseUrl", "https://llm.internal/v1").param("apiKey", "sk-1"))
                .andExpect(redirectedUrl("/admin/llm"));
        mvc.perform(post("/admin/llm/endpoints").param("name", "studio").param("provider", "LM_STUDIO")
                .param("baseUrl", " ").param("apiKey", " "))
                .andExpect(redirectedUrl("/admin/llm"));
        mvc.perform(post("/admin/llm/models").param("name", "plain").param("endpoint", "studio")
                .param("remoteModelId", "qwen"))
                .andExpect(redirectedUrl("/admin/llm"));

        Assertions.assertThat(world.llmAdmin.endpoint("custom").apiKey()).isNotNull();
        Assertions.assertThat(world.llmAdmin.endpoint("studio").apiKey()).isNull();
        Assertions.assertThat(world.llmAdmin.endpoint("studio").baseUrl())
                .isEqualTo(URI.create("http://localhost:1234/v1"));
        Assertions.assertThat(world.llmAdmin.model("plain").capabilities()).isEmpty();
    }

    @Test
    void blankSearchesStayOnTheirPages() throws Exception {
        mvc.perform(get("/admin/products").param("externalId", " ")).andExpect(view().name("admin/product-search"));
        mvc.perform(get("/admin/categories").param("id", " ")).andExpect(model().attributeDoesNotExist("category"));
    }

    @Test
    void previewImagesPreferGalleryUrls() {
        StructuredData base = world.storeData("P", CoreWorld.GLASS, Map.of());
        StructuredData data = new StructuredData(base.id(), base.externalId(), 1, base.sourceBundleId(),
                base.categoryId(), base.facts(), List.of(), List.of(
                        image("img-1", List.of(URI.create("https://cdn/1.jpg"))),
                        image("img-2", List.of(URI.create("https://cdn/2.jpg"))),
                        image("img-3", List.of())), List.of(), Map.of(), base.createdAt());

        Assertions.assertThat(AdminUiController.displayUrls(data, Map.of("img-1", "https://a.allegroimg.com/1.jpg")))
                .containsExactly(Map.entry("img-1", URI.create("https://a.allegroimg.com/1.jpg")),
                        Map.entry("img-2", URI.create("https://cdn/2.jpg")));
    }

    @Test
    void invalidBaseUrlsAreFormErrorsAndStoredKeysSurviveBlankFields() throws Exception {
        mvc.perform(post("/admin/llm/endpoints").param("name", "bad").param("provider", "OPENAI_COMPATIBLE")
                .param("baseUrl", "http://host/a b")).andExpect(view().name("admin/error"));
        Assertions.assertThat(world.llmAdmin.endpoints()).noneMatch(e -> "bad".equals(e.name()));

        mvc.perform(post("/admin/llm/endpoints").param("name", "oa").param("provider", "OPENAI")
                .param("apiKey", "sk-1")).andExpect(redirectedUrl("/admin/llm"));
        mvc.perform(post("/admin/llm/endpoints").param("name", "oa").param("provider", "OPENAI")
                .param("apiKey", "").param("maxConcurrency", "3")).andExpect(redirectedUrl("/admin/llm"));
        Assertions.assertThat(world.llmAdmin.endpoint("oa").apiKey()).isNotNull();
        Assertions.assertThat(world.llmAdmin.endpoint("oa").maxConcurrency()).isEqualTo(3);
    }

    @Test
    void productPagesShowAnyStructuredDataAndDescriptionVersion() throws Exception {
        world.storeData("P", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));
        for (int i = 0; i < 2; i++) {
            world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
            world.descriptionService.submit(ExternalId.of("P"), new JobRequest.GenerateDescription(1, "pl-PL",
                    ModelSelection.NONE, false, i == 0 ? TemplateMode.NONE : TemplateMode.FORCE_NEW));
            world.runner.runNext();
        }
        world.structuredService.setCategory(ExternalId.of("P"), CoreWorld.CASES);

        mvc.perform(get("/admin/products/P")).andExpect(view().name("admin/product"))
                .andExpect(model().attribute("latestVersion", 2))
                .andExpect(model().attribute("dataVersions", org.hamcrest.Matchers.hasSize(2)))
                .andExpect(model().attribute("descriptionVersions", org.hamcrest.Matchers.hasSize(2)));
        mvc.perform(get("/admin/products/P").param("sd", "1").param("d", "1"))
                .andExpect(result -> Assertions.assertThat(((StructuredData) result.getModelAndView().getModel()
                        .get("data")).version()).isEqualTo(1))
                .andExpect(model().attributeExists("description", "preview"));
        Assertions.assertThat(world.descriptionService.version(ExternalId.of("P"), 1).versionCount()).isEqualTo(2);
        mvc.perform(get("/admin/products/P").param("d", "9")).andExpect(view().name("admin/error"));
    }

    @Test
    void categoryTreeCanBeBrowsedSearchedAndEdited() throws Exception {
        mvc.perform(get("/admin/categories")).andExpect(model().attributeExists("children"))
                .andExpect(model().attributeDoesNotExist("ancestors", "results"));
        mvc.perform(get("/admin/categories").param("id", "3").param("q", "etui"))
                .andExpect(model().attributeExists("ancestors", "results", "children"))
                .andExpect(model().attribute("q", "etui"));
        mvc.perform(get("/admin/categories").param("q", " ")).andExpect(model().attributeDoesNotExist("results"));

        mvc.perform(post("/admin/categories/add").param("parent", "3").param("id", "330001")
                .param("name", "Szkła na aparat").param("leaf", "true"))
                .andExpect(redirectedUrl("/admin/categories?id=3"));
        mvc.perform(post("/admin/categories/add").param("parent", " ").param("id", "9").param("name", "Dom"))
                .andExpect(redirectedUrl("/admin/categories"));
        mvc.perform(post("/admin/categories/add").param("id", "10").param("name", "Ogród"))
                .andExpect(redirectedUrl("/admin/categories"));
        mvc.perform(post("/admin/categories/2/edit").param("name", "Telefony"))
                .andExpect(redirectedUrl("/admin/categories?id=2"));
        mvc.perform(post("/admin/categories/2/retire")).andExpect(redirectedUrl("/admin/categories?id=2"));
        mvc.perform(post("/admin/categories/2/restore")).andExpect(redirectedUrl("/admin/categories?id=2"));
        mvc.perform(post("/admin/categories/add").param("id", "9").param("name", "Dom"))
                .andExpect(view().name("admin/error"));

        Assertions.assertThat(world.categoryAdmin.category(CategoryId.of("330001")).path())
                .isEqualTo(world.categoryAdmin.category(CoreWorld.GLASS).path() + " > Szkła na aparat");
        Assertions.assertThat(world.categoryAdmin.category(CoreWorld.GLASS).path())
                .startsWith("Elektronika > Telefony >");
        Assertions.assertThat(world.categoryAdmin.category(CategoryId.of("9")).leaf()).isFalse();
    }

    @Test
    void templatesCanBeListedOpenedAndRetired() throws Exception {
        world.storeData("P", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
        world.descriptionService.submit(ExternalId.of("P"), new JobRequest.GenerateDescription(null, "pl-PL",
                ModelSelection.NONE, false, TemplateMode.AUTO));
        world.runner.runNext();
        java.util.UUID id = world.templates.byId.keySet().iterator().next();

        mvc.perform(get("/admin/templates")).andExpect(view().name("admin/templates"))
                .andExpect(model().attribute("templates", org.hamcrest.Matchers.hasSize(1)))
                .andExpect(model().attribute("hasNext", false));
        mvc.perform(get("/admin/templates").param("page", "-3")).andExpect(model().attribute("page", 0));
        mvc.perform(get("/admin/templates/" + id)).andExpect(view().name("admin/template"))
                .andExpect(model().attributeExists("template", "preview"));
        mvc.perform(post("/admin/templates/" + id + "/retire")).andExpect(redirectedUrl("/admin/templates/" + id));
        Assertions.assertThat(world.templateAdmin.template(id).retired()).isTrue();
    }

    @Test
    void templateListsArePaged() throws Exception {
        for (int i = 0; i <= AdminUiController.PAGE_SIZE; i++) {
            String product = "P" + i;
            world.storeData(product, CoreWorld.GLASS, CoreWorld.glassFacts("iPhone " + i, "czarny", "5901234123457"));
            world.llm.drafts.add(CoreWorld.glassDraft("iPhone " + i, "czarny", "5901234123457"));
            world.descriptionService.submit(ExternalId.of(product), new JobRequest.GenerateDescription(null, "pl-PL",
                    ModelSelection.NONE, false, TemplateMode.FORCE_NEW));
            world.runner.runNext();
        }
        mvc.perform(get("/admin/templates")).andExpect(model().attribute("hasNext", true))
                .andExpect(model().attribute("templates", org.hamcrest.Matchers.hasSize(AdminUiController.PAGE_SIZE)));
        mvc.perform(get("/admin/templates").param("page", "1")).andExpect(model().attribute("hasNext", false));
    }

    @Test
    void promptPagesShowEveryVersionAndImportAFile() throws Exception {
        world.promptAdmin.create("glass", LlmStage.DESCRIPTION, false, "first");
        world.promptAdmin.addVersion("glass", "second");
        world.promptAdmin.assign(CoreWorld.GLASS, "glass");

        mvc.perform(get("/admin/prompts")).andExpect(model().attribute("versions",
                org.hamcrest.Matchers.hasEntry(org.hamcrest.Matchers.equalTo("glass"),
                        org.hamcrest.Matchers.hasSize(2))));
        mvc.perform(get("/admin/prompts/glass"))
                .andExpect(result -> Assertions.assertThat(((PromptVersion) result.getModelAndView().getModel()
                        .get("selected")).body()).isEqualTo("second"))
                .andExpect(model().attribute("categories", java.util.List.of(CoreWorld.GLASS)));
        mvc.perform(get("/admin/prompts/glass").param("v", "1"))
                .andExpect(result -> Assertions.assertThat(((PromptVersion) result.getModelAndView().getModel()
                        .get("selected")).body()).isEqualTo("first"));
        mvc.perform(get("/admin/prompts/glass").param("v", "9")).andExpect(view().name("admin/error"));

        world.promptFiles.toRead.add(new PromptBundle("imported", LlmStage.DESCRIPTION, false,
                java.util.List.of(new PromptBundle.Version(1, "text", null)),
                java.util.List.of(CategoryId.of("gone"))));
        mvc.perform(multipart("/admin/prompts/import").file("file", new byte[] {'{', '}'}))
                .andExpect(redirectedUrl("/admin/prompts"))
                .andExpect(flash().attribute("message", org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("1 new version(s)"),
                        org.hamcrest.Matchers.containsString("created imported"),
                        org.hamcrest.Matchers.containsString("not found here: gone"))));
        mvc.perform(multipart("/admin/prompts/import").file("file", new byte[] {'{', '}'}))
                .andExpect(flash().attribute("message",
                        "Imported: 0 new version(s), 0 category assignment(s); categories not found here: gone"));
    }

    @Test
    void editsAnEndpointAndAModelWithoutRetypingSecrets() throws Exception {
        world.llmAdmin.saveEndpoint(new pl.descgen.core.llm.LlmEndpoint("openai", LlmProvider.OPENAI,
                URI.create("https://api.openai.com/v1"), new pl.descgen.core.llm.ApiKey("sk-1"),
                Map.of("OpenAI-Project", "proj", "OpenAI-Organization", "org"), java.time.Duration.ofSeconds(90), 1,
                0));
        mvc.perform(get("/admin/llm").param("endpoint", "openai"))
                .andExpect(model().attribute("editHeaders", "OpenAI-Organization:\nOpenAI-Project:"))
                .andExpect(model().attributeExists("editEndpoint"))
                .andExpect(model().attributeDoesNotExist("editModel"));
        mvc.perform(get("/admin/llm").param("model", "vision")).andExpect(model().attributeExists("editModel"));
        mvc.perform(get("/admin/llm").param("model", "ghost")).andExpect(view().name("admin/error"));

        // an empty key keeps the key, a name without a value keeps the value, a removed line drops the header
        mvc.perform(post("/admin/llm/endpoints").param("name", "openai").param("provider", "OPENAI")
                        .param("apiKey", "").param("timeoutSeconds", "200").param("maxConcurrency", "3")
                        .param("extraHeaders", "OpenAI-Project:\n\n  X-Team: blue  "))
                .andExpect(redirectedUrl("/admin/llm"));
        pl.descgen.core.llm.LlmEndpoint saved = world.llmAdmin.endpoint("openai");
        Assertions.assertThat(saved.apiKey()).isEqualTo(new pl.descgen.core.llm.ApiKey("sk-1"));
        Assertions.assertThat(saved.extraHeaders()).containsExactlyInAnyOrderEntriesOf(
                Map.of("OpenAI-Project", "proj", "X-Team", "blue"));
        Assertions.assertThat(saved.timeout()).hasSeconds(200);
        // a form without the headers field (an older page) keeps them
        mvc.perform(post("/admin/llm/endpoints").param("name", "openai").param("provider", "OPENAI"));
        Assertions.assertThat(world.llmAdmin.endpoint("openai").extraHeaders()).hasSize(2);
        mvc.perform(post("/admin/llm/endpoints").param("name", "openai").param("provider", "OPENAI")
                .param("extraHeaders", "New-Header")).andExpect(view().name("admin/error"));
        mvc.perform(post("/admin/llm/endpoints").param("name", "openai").param("provider", "OPENAI")
                .param("extraHeaders", ": value")).andExpect(view().name("admin/error"));

        mvc.perform(post("/admin/llm/models").param("name", "vision").param("endpoint", "lmstudio")
                .param("remoteModelId", "qwen3-vl").param("maxRetries", "3").param("temperature", "0.5")
                .param("capabilities", "VISION", "JSON_SCHEMA")).andExpect(redirectedUrl("/admin/llm"));
        Assertions.assertThat(world.llmAdmin.model("vision").parameters()).isEqualTo(new ModelParameters(0.5, null, 3));
    }

    @Test
    void importsAModelsConfiguration() throws Exception {
        world.llmConfigFiles.toRead = new LlmConfiguration(
                List.of(new LlmConfiguration.Endpoint("lan", LlmProvider.LM_STUDIO,
                        URI.create("http://localhost:1234/v1"), null, true, Map.of(), List.of("X-Team"),
                        java.time.Duration.ofMinutes(2), 1)),
                List.of(new LlmModel("vision", "lan", "other", ModelParameters.DEFAULT, java.util.Set.of(), 0)),
                Map.of());
        mvc.perform(multipart("/admin/llm/import").file("file", new byte[] {'{', '}'}))
                .andExpect(redirectedUrl("/admin/llm"))
                .andExpect(flash().attribute("message", "Imported: 1 endpoint(s), 0 model(s), 0 stage default(s); "
                        + "already here, kept as they are: model vision; not in the file, enter them by editing the "
                        + "endpoint: lan: API key, lan: header X-Team"));
        Assertions.assertThat(world.llmAdmin.endpoint("lan").timeout()).hasSeconds(120);
    }

    @Test
    void productPageListsTheModelOfEveryStage() throws Exception {
        world.storeData("P", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
        world.descriptionService.submit(ExternalId.of("P"), new JobRequest.GenerateDescription(null, "pl-PL",
                ModelSelection.NONE, false, TemplateMode.NONE));
        world.runner.runNext();

        mvc.perform(get("/admin/products/P")).andExpect(model().attribute("stageModels",
                org.hamcrest.Matchers.hasEntry(LlmStage.DESCRIPTION, "writer")));
    }

    @Test
    void productWithoutADescriptionStillShowsItsExtractionModels() throws Exception {
        StructuredData stored = world.storeData("Q", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "czarny",
                "5901234123457"));
        world.structured.save(new StructuredData(java.util.UUID.randomUUID(), stored.externalId(), 2,
                stored.sourceBundleId(), stored.categoryId(), stored.facts(), List.of(), List.of(), List.of(),
                java.util.Map.of(LlmStage.EXTRACTION, "vision", LlmStage.CATEGORY, "writer"), stored.createdAt()));

        mvc.perform(get("/admin/products/Q"))
                .andExpect(model().attribute("description", org.hamcrest.Matchers.nullValue()))
                .andExpect(model().attribute("dataModels", java.util.Map.of(LlmStage.EXTRACTION, "vision",
                        LlmStage.CATEGORY, "writer")));
    }

    private static ProductImage image(String id, List<URI> urls) {
        return new ProductImage(id, "h-" + id, 0, 10, 10, urls, "image/jpeg", null);
    }
}
