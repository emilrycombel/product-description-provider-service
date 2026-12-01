package pl.descgen.core.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import pl.descgen.core.category.CategoryAssignment;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.Hashing;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.Names;
import pl.descgen.core.extraction.ProductIdentity;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.prompt.PromptVersion;
import pl.descgen.core.template.TemplateMode;

class ValueObjectsTest {

    @Test
    void externalAndCategoryIds() {
        assertThat(ExternalId.of("SKU-1.a:b_c").toString()).isEqualTo("SKU-1.a:b_c");
        assertThatThrownBy(() -> ExternalId.of("has space")).isInstanceOf(InvalidInputException.class);
        // "." and ".." would be normalised away in the URLs built from the id
        assertThatThrownBy(() -> ExternalId.of(".")).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> ExternalId.of("..")).isInstanceOf(InvalidInputException.class);
        assertThat(ExternalId.of(".a").value()).isEqualTo(".a");
        assertThat(CategoryId.of("257689").toString()).isEqualTo("257689");
        assertThatThrownBy(() -> CategoryId.of("")).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> Names.requireValid("model", "Upper")).hasMessageContaining("model name");
    }

    @Test
    void hashing() {
        assertThat(Hashing.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void endpointValidation() {
        LlmEndpoint endpoint = new LlmEndpoint("lm", LlmProvider.LM_STUDIO, URI.create("http://h:1/v1"), null,
                Map.of("X-A", "1"), Duration.ofSeconds(5), 2, 1);

        assertThat(endpoint.withVersion(2).version()).isEqualTo(2);
        assertThat(endpoint.withApiKeyIfAbsent(new ApiKey("k")).apiKey()).isEqualTo(new ApiKey("k"));
        assertThat(endpoint.withApiKeyIfAbsent(null)).isSameAs(endpoint);
        assertThat(LlmProvider.OPENAI_COMPATIBLE.defaultBaseUrl()).isEmpty();
        assertThatThrownBy(() -> new LlmEndpoint("lm", LlmProvider.OPENAI, URI.create("https://x"), null, Map.of(),
                Duration.ofSeconds(5), 1, 1)).hasMessageContaining("requires an API key");
        assertThatThrownBy(() -> new LlmEndpoint("lm", LlmProvider.LM_STUDIO, URI.create("ftp://x"), null, Map.of(),
                Duration.ofSeconds(5), 1, 1)).hasMessageContaining("http or https");
        assertThatThrownBy(() -> new LlmEndpoint("lm", LlmProvider.LM_STUDIO, URI.create("x"), null, Map.of(),
                Duration.ofSeconds(5), 1, 1)).hasMessageContaining("http or https");
        assertThatThrownBy(() -> new LlmEndpoint("lm", LlmProvider.LM_STUDIO, URI.create("http://x"), null, Map.of(),
                Duration.ZERO, 1, 1)).hasMessageContaining("timeout");
        assertThatThrownBy(() -> new LlmEndpoint("lm", LlmProvider.LM_STUDIO, URI.create("http://x"), null, Map.of(),
                Duration.ofSeconds(1), 0, 1)).hasMessageContaining("maxConcurrency");
        assertThatThrownBy(() -> new ApiKey(" ")).isInstanceOf(InvalidInputException.class);
        assertThat(new ApiKey("secret").toString()).doesNotContain("secret");
    }

    @Test
    void modelValidation() {
        LlmModel model = new LlmModel("m", "e", "remote", ModelParameters.DEFAULT, Set.of(Capability.VISION), 1);
        LlmEndpoint endpoint = new LlmEndpoint("e", LlmProvider.LITELLM, URI.create("http://x"), null, Map.of(),
                Duration.ofSeconds(1), 1, 3);

        assertThat(model.supports(Set.of(Capability.VISION))).isTrue();
        assertThat(model.withVersion(4).version()).isEqualTo(4);
        assertThat(new ResolvedModel(model, endpoint).cacheKey()).isEqualTo("m@1/e@3");
        assertThat(new LlmModel("m", "e", "r", ModelParameters.DEFAULT, Set.of(), 1).capabilities()).isEmpty();
        assertThatThrownBy(() -> new LlmModel("m", "e", " ", ModelParameters.DEFAULT, Set.of(), 1))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> new ModelParameters(3.0, null, 0)).hasMessageContaining("temperature");
        assertThatThrownBy(() -> new ModelParameters(null, 10, 0)).hasMessageContaining("maxOutputTokens");
        assertThatThrownBy(() -> new ModelParameters(null, null, 9)).hasMessageContaining("maxRetries");
    }

    @Test
    void stages() {
        assertThat(LlmStage.VISION.fallback()).contains(LlmStage.EXTRACTION);
        assertThat(LlmStage.CATEGORY.fallback()).contains(LlmStage.EXTRACTION);
        assertThat(LlmStage.DESCRIPTION.fallback()).isEmpty();
        assertThat(LlmStage.VISION.requiredCapabilities()).containsExactly(Capability.VISION);
        assertThat(ModelSelection.of(LlmStage.POLISH, "p").requestedFor(LlmStage.POLISH)).contains("p");
        assertThat(JobStatus.RUNNING.active()).isTrue();
        assertThat(JobStatus.FAILED.active()).isFalse();
    }

    @Test
    void sourcesAndImages() {
        assertThatThrownBy(() -> new SourceImage(null, null, null, null)).hasMessageContaining("exactly one");
        assertThatThrownBy(() -> new SourceImage(null, "AA==", "text/plain", null)).hasMessageContaining("image/*");
        assertThatThrownBy(() -> new SourceBundle("s", null, List.of(), List.of(), List.of()))
                .hasMessageContaining("no titles");
        assertThatThrownBy(() -> new SourceBundle(" ", null, List.of("t"), List.of(), List.of()))
                .hasMessageContaining("supplierId");
        assertThatThrownBy(() -> new SourceBundle("s", null, List.of("x".repeat(50_001)), List.of(), List.of()))
                .hasMessageContaining("exceeds");
        assertThatThrownBy(() -> new SourceBundle("s", null, List.of("t"), List.of(),
                java.util.Collections.nCopies(31, SourceImage.ofUrl(URI.create("https://x/1.jpg")))))
                .hasMessageContaining("more than 30 images");
        assertThat(new SourceBundle("s", null, List.of(), List.of(),
                List.of(SourceImage.ofUrl(URI.create("https://x/1.jpg")))).hasText()).isFalse();
        assertThat(new Provenance("s", SourceField.TITLE, null, "x".repeat(300), null).snippet()).hasSize(200);
        assertThatThrownBy(() -> new ExtractedFact("k", " ", null, FactSubject.PRODUCT, Provenance.manual(), 1.0))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> new ExtractedFact("k", "v", null, FactSubject.PRODUCT, Provenance.manual(), 1.5))
                .hasMessageContaining("confidence");
        assertThat(ImageRole.UNRELATED.usableInDescription()).isFalse();
        assertThat(new ProductImage("i", "h", 0, 1, 1, List.of(), "image/png", null).allowedInDescription()).isTrue();
    }

    @Test
    void jobRequestsAndIdentity() {
        assertThatThrownBy(() -> new JobRequest.Extraction(List.of(), null, ModelSelection.NONE))
                .hasMessageContaining("sources required");
        assertThatThrownBy(() -> new JobRequest.GenerateDescription(null, "en-GB", ModelSelection.NONE, false,
                TemplateMode.AUTO)).hasMessageContaining("only pl-PL");
        assertThat(new ProductIdentity("Case", "Ringke", null).memoryKey()).isEqualTo("ringke||case");
        assertThat(new ProductIdentity("Case", null, null).searchText()).isEqualTo("Case");
        assertThat(new ProductIdentity("Case", null, null, List.of("etui na telefon", "pokrowiec")).searchText())
                .isEqualTo("etui na telefon pokrowiec");
        assertThatThrownBy(() -> new ProductIdentity(" ", null, null)).isInstanceOf(InvalidInputException.class);
        assertThat(CategoryAssignment.unresolved("x").needsReview()).isTrue();
        assertThatThrownBy(() -> new PromptVersion(java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "p", 1,
                " ", java.time.Instant.now())).isInstanceOf(InvalidInputException.class);
    }
}
