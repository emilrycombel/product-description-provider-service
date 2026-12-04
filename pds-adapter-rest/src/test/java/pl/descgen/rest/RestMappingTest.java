package pl.descgen.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.description.Description;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.description.GenerationInfo;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.job.JobType;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.in.DescriptionView;
import pl.descgen.core.product.ImageAnalysis;
import pl.descgen.core.product.ImageRole;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.SourceBundle;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.template.TemplateMode;
import pl.descgen.core.testing.CoreWorld;

/** Request conversion and response mapping without the web layer. */
class RestMappingTest {

    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");

    @Test
    void sourcesConvertWithAndWithoutOptionalParts() {
        Dtos.SourceDto full = new Dtos.SourceDto("a", "de", List.of("Panzerglas"), List.of("9H"),
                List.of(new Dtos.ImageDto("https://cdn.example/1.jpg", null, null, "https://a.allegroimg.com/1.jpg"),
                        new Dtos.ImageDto(null, "AQID", "image/png", null)));
        SourceBundle bundle = full.toDomain();

        assertThat(bundle.language()).isEqualTo("de");
        assertThat(bundle.images()).hasSize(2);
        assertThat(bundle.images().get(0).url()).isEqualTo(URI.create("https://cdn.example/1.jpg"));
        assertThat(bundle.images().get(1).url()).isNull();

        SourceBundle bare = new Dtos.SourceDto("b", null, List.of("t"), null, null).toDomain();
        assertThat(bare.descriptions()).isEmpty();
        assertThat(bare.images()).isEmpty();
    }

    @Test
    void extractionRequestCarriesCategoryAndModels() {
        Dtos.SourceDto source = new Dtos.SourceDto("a", null, List.of("t"), null, null);

        JobRequest.Extraction withBoth = new Dtos.ExtractionRequest(List.of(source), "3",
                Map.of("extraction", "vision")).toDomain();
        JobRequest.Extraction bare = new Dtos.ExtractionRequest(List.of(source), null, null).toDomain();

        assertThat(withBoth.categoryId()).isEqualTo(CategoryId.of("3"));
        assertThat(withBoth.models().requestedFor(LlmStage.EXTRACTION)).contains("vision");
        assertThat(bare.categoryId()).isNull();
        assertThat(bare.models().requested()).isEmpty();
        assertThat(Dtos.models(Map.of()).requested()).isEmpty();
    }

    @Test
    void descriptionRequestDefaultsAndModelShorthand() {
        JobRequest.GenerateDescription defaults =
                new Dtos.DescriptionRequest(null, null, null, null, null).toDomain(null);
        assertThat(defaults.language()).isEqualTo(JobRequest.GenerateDescription.DEFAULT_LANGUAGE);
        assertThat(defaults.polish()).isTrue();
        assertThat(defaults.templateMode()).isEqualTo(TemplateMode.AUTO);
        assertThat(defaults.models().requested()).isEmpty();

        JobRequest.GenerateDescription shorthand = new Dtos.DescriptionRequest(2, "pl-PL", Map.of("polish", "p"),
                false, "none").toDomain("writer");
        assertThat(shorthand.models().requestedFor(LlmStage.DESCRIPTION)).contains("writer");
        assertThat(shorthand.models().requestedFor(LlmStage.POLISH)).contains("p");
        assertThat(shorthand.polish()).isFalse();
        assertThat(shorthand.templateMode()).isEqualTo(TemplateMode.NONE);

        JobRequest.GenerateDescription explicit = new Dtos.DescriptionRequest(null, null,
                Map.of("description", "explicit"), true, null).toDomain("ignored");
        assertThat(explicit.models().requestedFor(LlmStage.DESCRIPTION)).contains("explicit");
    }

    @Test
    void endpointRequestDefaultsAndValidation() {
        LlmEndpoint full = new Dtos.EndpointRequest("openai_compatible", "https://llm.internal/v1", "sk-1",
                Map.of("X-Org", "o"), 30, 4).toDomain("custom");
        assertThat(full.apiKey()).isNotNull();
        assertThat(full.extraHeaders()).containsEntry("X-Org", "o");
        assertThat(full.timeout().toSeconds()).isEqualTo(30);
        assertThat(full.maxConcurrency()).isEqualTo(4);

        LlmEndpoint defaults = new Dtos.EndpointRequest("lm_studio", null, " ", null, null, null).toDomain("lm");
        assertThat(defaults.baseUrl()).isEqualTo(URI.create("http://localhost:1234/v1"));
        assertThat(defaults.apiKey()).isNull();
        assertThat(defaults.timeout().toSeconds()).isEqualTo(Dtos.EndpointRequest.DEFAULT_TIMEOUT_SECONDS);
        assertThat(defaults.maxConcurrency()).isEqualTo(1);

        assertThatThrownBy(() -> new Dtos.EndpointRequest("openai_compatible", null, null, null, null, null)
                .toDomain("x")).isInstanceOf(InvalidInputException.class).hasMessageContaining("baseUrl");
        assertThatThrownBy(() -> new Dtos.EndpointRequest("nonsense", null, null, null, null, null).toDomain("x"))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("provider must be one of")
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void openAiUpdatesMayOmitTheStoredKey() {
        Dtos.EndpointRequest update = new Dtos.EndpointRequest("openai", null, null, null, null, null);

        assertThat(update.toDomain("o", new ApiKey("sk-stored")).apiKey()).isEqualTo(new ApiKey("sk-stored"));
        assertThatThrownBy(() -> update.toDomain("o", null)).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("requires an API key");
    }

    @Test
    void modelRequestDefaults() {
        LlmModel bare = new Dtos.ModelRequest("lm", "qwen", null, null, null, null).toDomain("q");
        LlmModel tuned = new Dtos.ModelRequest("lm", "qwen", 0.5, 1000, 3, List.of("vision")).toDomain("q");

        assertThat(bare.capabilities()).isEmpty();
        assertThat(bare.parameters().maxRetries()).isEqualTo(1);
        assertThat(tuned.capabilities()).containsExactly(Capability.VISION);
        assertThat(tuned.parameters().maxRetries()).isEqualTo(3);
    }

    @Test
    void jobsLinkTheirResultOnlyWhenThereIsOne() {
        Job queued = Job.queued(UUID.randomUUID(), JobType.IMPORT_CATEGORIES, null, "h",
                new JobRequest.ImportCategories("f"), NOW);
        Job done = new Job(queued.id(), JobType.IMPORT_CATEGORIES, null, "h", JobStatus.SUCCEEDED, queued.request(),
                "/api/v1/categories", null, 1, NOW, NOW, NOW);

        assertThat(Responses.job(queued)).containsEntry("externalId", null);
        assertThat(links(Responses.job(queued))).containsOnlyKeys("self");
        assertThat(links(Responses.job(done))).containsKeys("self", "result");
    }

    @Test
    void imagesPreferGalleryUrlsThenSourceUrls() {
        CoreWorld world = new CoreWorld();
        StructuredData base = world.storeData("P", CoreWorld.GLASS, Map.of());
        StructuredData data = new StructuredData(base.id(), base.externalId(), 1, base.sourceBundleId(),
                base.categoryId(), base.facts(), List.of(), List.of(
                        image("img-1", List.of(URI.create("https://cdn/1.jpg")),
                                new ImageAnalysis(ImageRole.PRODUCT_ONLY, List.of("glass"))),
                        image("img-2", List.of(URI.create("https://cdn/2.jpg")), null),
                        image("img-3", List.of(), null)), List.of(), Map.of(), NOW);
        Map<String, String> gallery = Map.of("img-1", "https://a.allegroimg.com/1.jpg");

        assertThat(Responses.displayUrls(data, gallery)).containsExactly(
                Map.entry("img-1", URI.create("https://a.allegroimg.com/1.jpg")),
                Map.entry("img-2", URI.create("https://cdn/2.jpg")));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> images = (List<Map<String, Object>>) Responses.structuredData(data, gallery)
                .get("images");
        assertThat(images.get(0)).containsEntry("role", ImageRole.PRODUCT_ONLY)
                .containsEntry("depicts", List.of("glass"));
        assertThat(images.get(1)).containsEntry("role", null).containsEntry("depicts", List.of());
    }

    @Test
    void staleTemplatedDescriptionsLinkTheirSources() {
        DescriptionDraft draft = CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457");
        UUID template = UUID.randomUUID();
        Description d = new Description(UUID.randomUUID(), ExternalId.of("P"), 1, "pl-PL", UUID.randomUUID(), 1,
                "hash", UUID.randomUUID(), "d@1", template, draft.title(), draft.sections(), draft.gpsr(),
                List.of(), new GenerationInfo(Map.of(LlmStage.DESCRIPTION, "m"), true, true, 0), NOW);

        Map<String, Object> links = links(Responses.description(new DescriptionView(d, true, 3, Map.of(), 2)));

        assertThat(links).containsKeys("latest-structured-data", "template");
        assertThat(links(Responses.description(new DescriptionView(d, false, 1, Map.of(), 1))))
                .containsKey("template").doesNotContainKey("latest-structured-data");
    }

    @Test
    void rootCategoriesHaveNoParent() {
        Category root = new Category(CategoryId.of("1"), null, "Elektronika", "Elektronika", false, false);

        assertThat(Responses.category(root)).containsEntry("parentId", null);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> links(Map<String, ?> resource) {
        return (Map<String, Object>) resource.get("_links");
    }

    private static ProductImage image(String id, List<URI> urls, ImageAnalysis analysis) {
        return new ProductImage(id, "h-" + id, 0, 10, 10, urls, "image/jpeg", analysis);
    }
}
