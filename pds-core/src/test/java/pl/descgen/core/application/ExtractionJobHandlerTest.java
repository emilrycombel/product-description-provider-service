package pl.descgen.core.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.descgen.core.category.CategoryChoice;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.extraction.ImageReading;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.product.ExtractedFact;
import pl.descgen.core.product.FactSubject;
import pl.descgen.core.product.ImageAnalysis;
import pl.descgen.core.product.ImageRole;
import pl.descgen.core.product.Provenance;
import pl.descgen.core.product.SourceBundle;
import pl.descgen.core.product.SourceField;
import pl.descgen.core.product.SourceImage;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.testing.CoreWorld;

class ExtractionJobHandlerTest {

    private static final ExternalId PRODUCT = ExternalId.of("GLASS-IP16");

    private CoreWorld world;

    private static ExtractedFact fact(String key, String value, String supplier, SourceField field,
            FactSubject subject, String imageId) {
        return new ExtractedFact(key, value, null, subject, new Provenance(supplier, field, imageId, null, null), 0.8);
    }

    @BeforeEach
    void setUp() {
        world = new CoreWorld(Map.of("hurt-a", 10)).configured();
        world.fetcher.with("https://a.example/1.jpg", "same:big-copy-xxxxxxxx")
                .with("https://b.example/1.jpg", "same:small")
                .with("https://b.example/2.jpg", "other:phone");
        world.llm.textFacts.put("hurt-a", List.of(
                fact("hardness", "9H", "hurt-a", SourceField.DESCRIPTION, FactSubject.PRODUCT, null),
                fact("color", "przezroczysty", "hurt-a", SourceField.DESCRIPTION, FactSubject.PRODUCT, null)));
        world.llm.textFacts.put("hurt-b", List.of(
                fact("hardness", "9 H", "hurt-b", SourceField.TITLE, FactSubject.PRODUCT, null)));
        world.llm.imageReadings.put("img-2", new ImageReading(
                new ImageAnalysis(ImageRole.PRODUCT_ON_DEVICE, List.of("phone with glass")),
                List.of(fact("color", "czarny", "hurt-b", SourceField.IMAGE, FactSubject.CONTEXT, "img-2"))));
        world.llm.categoryChoice = new CategoryChoice(CoreWorld.GLASS, 0.9, "tempered glass");
    }

    private JobRequest.Extraction request(CategoryId categoryId) {
        return new JobRequest.Extraction(List.of(
                new SourceBundle("hurt-a", "de", List.of("Panzerglas iPhone 16 9H"), List.of("<p>9H Härte</p>"),
                        List.of(new SourceImage(URI.create("https://a.example/1.jpg"), null, null,
                                "https://a.allegroimg.com/1.jpg"))),
                new SourceBundle("hurt-b", null, List.of("Tempered glass iPhone 16"), List.of(), List.of(
                        SourceImage.ofUrl(URI.create("https://b.example/1.jpg")),
                        SourceImage.ofUrl(URI.create("https://b.example/2.jpg")),
                        SourceImage.ofUrl(URI.create("https://blocked.example/x.jpg"))))),
                categoryId, ModelSelection.NONE);
    }

    private StructuredData run(JobRequest.Extraction request) {
        JobTicket ticket = world.structuredService.submitExtraction(PRODUCT, request);
        assertThat(world.runner.runNext()).isTrue();
        Job job = world.jobQueries.get(ticket.jobId());
        assertThat(job.status()).as("job %s", job).isEqualTo(JobStatus.SUCCEEDED);
        assertThat(job.resultRef()).isEqualTo("/api/v1/products/GLASS-IP16/structured-data/versions/1");
        return world.structuredService.latest(PRODUCT);
    }

    @Test
    void runsTheWholePipeline() {
        StructuredData data = run(request(null));

        assertThat(data.categoryId()).isEqualTo(CoreWorld.GLASS);
        assertThat(data.images()).hasSize(2);
        assertThat(data.images().get(0).sourceUrls()).hasSize(2);
        assertThat(data.images().get(1).analysis()).isNotNull();
        assertThat(data.warnings()).anyMatch(w -> w.contains("image skipped"));
        assertThat(data.firstValue("color")).contains("przezroczysty");
        assertThat(data.fact("hardness").orElseThrow().provenance()).hasSize(2);
        assertThat(data.firstValue("brand")).contains("Spigen");
        assertThat(data.firstValue("series")).contains("AluminaCore");
        assertThat(world.galleries.findAll(PRODUCT)).containsEntry("img-1", "https://a.allegroimg.com/1.jpg");
        assertThat(data.models()).containsKeys(LlmStage.EXTRACTION, LlmStage.VISION, LlmStage.CATEGORY);
        assertThat(world.products.exists(PRODUCT)).isTrue();
        assertThat(world.bundles.saved).hasSize(1);
    }

    @Test
    void usesTheCallersCategoryWithoutAskingTheModel() {
        StructuredData data = run(request(CoreWorld.CASES));

        assertThat(data.categoryId()).isEqualTo(CoreWorld.CASES);
        assertThat(world.llm.calls).doesNotContain("category");
        assertThat(data.models()).doesNotContainKey(LlmStage.CATEGORY);
    }

    @Test
    void lowConfidenceLeavesTheCategoryForAPerson() {
        world.llm.categoryChoice = new CategoryChoice(CoreWorld.GLASS, 0.2, "unsure");

        StructuredData data = run(request(null));

        assertThat(data.categoryId()).isNull();
        assertThat(data.warnings()).anyMatch(w -> w.contains("category needs review"));
    }

    @Test
    void textOnlySourcesSkipVisionAndInlineImagesWork() {
        String inline = Base64.getEncoder()
                .encodeToString("inline:img".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        JobRequest.Extraction request = new JobRequest.Extraction(List.of(
                new SourceBundle("hurt-a", null, List.of(), List.of("Szkło hartowane do iPhone 16 " + "x".repeat(400)),
                        List.of(new SourceImage(null, inline, "image/png", null)))), null, ModelSelection.NONE);

        StructuredData data = run(request);

        assertThat(data.images()).singleElement().extracting(i -> i.mediaType()).isEqualTo("image/png");
        assertThat(world.llm.calls).contains("identify:vision");
    }

    @Test
    void failsFastWhenNoModelIsConfigured() {
        world.defaults.byStage.clear();
        JobTicket ticket = world.structuredService.submitExtraction(PRODUCT, request(null));

        world.runner.runNext();

        Job job = world.jobQueries.get(ticket.jobId());
        assertThat(job.status()).isEqualTo(JobStatus.FAILED);
        assertThat(job.error()).isNotNull();
        assertThat(job.error().code()).isEqualTo("NO_MODEL_CONFIGURED");
        assertThat(world.bundles.saved).isEmpty();
    }

    @Test
    void rejectsJobsOfAnotherType() {
        Job foreign = Job.queued(java.util.UUID.randomUUID(), pl.descgen.core.job.JobType.EXTRACT_STRUCTURED_DATA,
                PRODUCT, "h", new JobRequest.ImportCategories("x"), CoreWorld.T0);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> world.extraction.handle(foreign))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void galleryUrlsFollowImageContentNotPosition() {
        run(request(CoreWorld.GLASS));
        assertThat(world.structuredService.galleryUrls(PRODUCT))
                .containsEntry("img-1", "https://a.allegroimg.com/1.jpg");

        // the phone photo now comes first and the glass photo arrives without a gallery URL
        JobRequest.Extraction reordered = new JobRequest.Extraction(List.of(
                new SourceBundle("hurt-b", null, List.of("Tempered glass iPhone 16"), List.of(), List.of(
                        SourceImage.ofUrl(URI.create("https://b.example/2.jpg")),
                        SourceImage.ofUrl(URI.create("https://a.example/1.jpg"))))),
                CoreWorld.GLASS, ModelSelection.NONE);
        JobTicket ticket = world.structuredService.submitExtraction(PRODUCT, reordered);
        world.runner.runNext();
        assertThat(world.jobQueries.get(ticket.jobId()).status()).isEqualTo(JobStatus.SUCCEEDED);

        StructuredData second = world.structuredService.latest(PRODUCT);
        String glassId = second.images().stream()
                .filter(image -> image.sourceUrls().contains(URI.create("https://a.example/1.jpg")))
                .findFirst().orElseThrow().id();
        assertThat(glassId).isNotEqualTo("img-1");
        assertThat(world.structuredService.galleryUrls(PRODUCT))
                .containsExactly(Map.entry(glassId, "https://a.allegroimg.com/1.jpg"));
    }
}
