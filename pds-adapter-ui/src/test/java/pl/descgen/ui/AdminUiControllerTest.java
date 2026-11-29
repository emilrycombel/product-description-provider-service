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
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.StructuredData;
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
        mvc.perform(post("/admin/llm/defaults").param("stage", "VISION").param("model", "m"))
                .andExpect(redirectedUrl("/admin/llm"));
        mvc.perform(post("/admin/llm/models/m/test")).andExpect(view().name("admin/fragments :: probe"));
        mvc.perform(get("/admin/llm/endpoints/lite/remote-models"))
                .andExpect(model().attribute("remoteModels", List.of("model-a", "model-b")));
        mvc.perform(post("/admin/llm/models/m/delete")).andExpect(view().name("admin/error"));
        mvc.perform(post("/admin/llm/defaults").param("stage", "VISION").param("model", ""));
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

    private static ProductImage image(String id, List<URI> urls) {
        return new ProductImage(id, "h-" + id, 0, 10, 10, urls, "image/jpeg", null);
    }
}
