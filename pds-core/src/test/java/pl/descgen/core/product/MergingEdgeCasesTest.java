package pl.descgen.core.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.extraction.AttributeCatalog;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.extraction.ImageDeduplicator;
import pl.descgen.core.extraction.ImageFingerprint;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.testing.CoreWorld;

class MergingEdgeCasesTest {

    private static Fact only(MergeResult result, String key) {
        return result.facts().stream().filter(f -> f.key().equals(key)).findFirst().orElseThrow();
    }

    private static ExtractedFact fact(String key, String value, String unit, String supplier, SourceField field) {
        return new ExtractedFact(key, value, unit, FactSubject.PRODUCT,
                new Provenance(supplier, field, field == SourceField.IMAGE ? "img-1" : null, null, null), 0.8);
    }

    @Test
    void modelIdentifiersKeepTheirDecimals() {
        assertThat(ValueNormalizer.normalize("AB1.0", null)).isNotEqualTo(ValueNormalizer.normalize("AB1", null));
        assertThat(ValueNormalizer.normalize("AB-1.0", null)).isNotEqualTo(ValueNormalizer.normalize("AB-1", null));
        assertThat(ValueNormalizer.normalize("AB 1.0", null)).isNotEqualTo(ValueNormalizer.normalize("AB 1", null));
        assertThat(ValueNormalizer.normalize("-2.0 °C", null)).isEqualTo("-2°c");
        // a quantity loses its zeros, the same text as a model name does not
        assertThat(ValueNormalizer.normalize("hardness", "9.0H", null)).isEqualTo("9h");
        assertThat(ValueNormalizer.normalize("model", "9.0H", null))
                .isNotEqualTo(ValueNormalizer.normalize("model", "9H", null));
        // text around a number is left alone: no partial rewrite inside a phrase
        assertThat(ValueNormalizer.normalize("size 2.0 cm", null)).isEqualTo("size 2.0cm");
        assertThat(ValueNormalizer.normalize("1.0", "mm")).isEqualTo(ValueNormalizer.normalize("1", "mm"));
        assertThat(ValueNormalizer.normalize("2,50 kg", null)).isEqualTo("2.50kg");
    }

    @Test
    void listValuesKeepUnitsAndAgreementRaisesConfidence() {
        MergeResult result = new FactMerger().merge(List.of(
                fact("compatibleModels", "iPhone 16", null, "a", SourceField.TITLE),
                fact("compatibleModels", "iPhone 16", null, "b", SourceField.TITLE),
                fact("specialFeatures", "120", "Hz", "a", SourceField.DESCRIPTION)), SupplierPriorities.NONE);

        Fact models = only(result, "compatibleModels");
        assertThat(models.confidence()).isGreaterThan(0.8);
        assertThat(only(result, "specialFeatures").values()).containsExactly("120 Hz");
    }

    @Test
    void singleSourceListValuesAreFlaggedWhenImagesAddASupplier() {
        MergeResult result = new FactMerger().merge(List.of(
                fact("compatibleModels", "iPhone 16", null, "a", SourceField.TITLE),
                fact("compatibleModels", "iPhone 15", null, "b", SourceField.IMAGE)), SupplierPriorities.NONE);

        assertThat(result.warnings()).anyMatch(w -> w.contains("'iPhone 15' only from supplier b"));
    }

    @Test
    void nanIsNeverAValidNumber() {
        assertThatThrownBy(() -> new ModelParameters(Double.NaN, null, 1)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> new ExtractedFact("color", "red", null, FactSubject.PRODUCT, Provenance.manual(),
                Double.NaN)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    void endpointUrlsNeedAHost() {
        assertThatThrownBy(() -> new LlmEndpoint("x", LlmProvider.OPENAI_COMPATIBLE, URI.create("http:///v1"), null,
                Map.of(), Duration.ofSeconds(5), 1, 0)).hasMessageContaining("must name a server");
        assertThat(new LlmEndpoint("x", LlmProvider.OPENAI_COMPATIBLE, URI.create("http://localhost:1234/v1"), null,
                Map.of(), Duration.ofSeconds(5), 1, 0).baseUrl().getHost()).isEqualTo("localhost");
    }

    @Test
    void onlyNumericLoopbackAddressesMayCarryKeysOverHttp() {
        assertThat(keyed("http://127.0.0.1:4000/v1").sendsKeyInCleartext()).isFalse();
        assertThat(keyed("http://localhost:4000/v1").sendsKeyInCleartext()).isFalse();
        assertThat(keyed("http://127.example.com/v1").sendsKeyInCleartext()).isTrue();
        assertThat(keyed("https://127.example.com/v1").sendsKeyInCleartext()).isFalse();
    }

    private static LlmEndpoint keyed(String url) {
        return new LlmEndpoint("x", LlmProvider.LITELLM, URI.create(url), new pl.descgen.core.llm.ApiKey("k"),
                Map.of(), Duration.ofSeconds(5), 1, 0);
    }

    @Test
    void olderVersionsGetGalleryUrlsByImageContent() {
        StructuredData base = new CoreWorld().storeData("P", CoreWorld.GLASS, Map.of());
        StructuredData v1 = new StructuredData(base.id(), base.externalId(), 1, base.sourceBundleId(),
                base.categoryId(), base.facts(), List.of(), List.of(image("img-1", "A"), image("img-2", "B")),
                List.of(), Map.of(), base.createdAt());
        StructuredData v2 = new StructuredData(base.id(), base.externalId(), 2, base.sourceBundleId(),
                base.categoryId(), base.facts(), List.of(), List.of(image("img-1", "B"), image("img-2", "A")),
                List.of(), Map.of(), base.createdAt());
        Map<String, String> stored = Map.of("img-1", "https://gallery/B.jpg", "img-2", "https://gallery/A.jpg");

        assertThat(GalleryUrls.forVersion(v1, v2, stored))
                .containsEntry("img-1", "https://gallery/A.jpg").containsEntry("img-2", "https://gallery/B.jpg");
        assertThat(GalleryUrls.forVersion(v2, v2, stored)).isSameAs(stored);
    }

    private static ProductImage image(String id, String sha) {
        return new ProductImage(id, sha, 0, 10, 10, List.of(), "image/jpeg", null);
    }

    @Test
    void contentHashesSeparateComponentsUnambiguously() {
        StructuredData base = new CoreWorld().storeData("P", CoreWorld.GLASS, Map.of());
        StructuredData twoValues = base.withFacts(base.id(), 2, List.of(new Fact("k", List.of("a", "b"), null,
                List.of(Provenance.manual()), 1.0)), base.createdAt());
        StructuredData oneValue = base.withFacts(base.id(), 2, List.of(new Fact("k", List.of("a\u001fb"), null,
                List.of(Provenance.manual()), 1.0)), base.createdAt());
        StructuredData emptyUnit = base.withFacts(base.id(), 2, List.of(new Fact("k", List.of("a"), "",
                List.of(Provenance.manual()), 1.0)), base.createdAt());
        StructuredData noUnit = base.withFacts(base.id(), 2, List.of(new Fact("k", List.of("a"), null,
                List.of(Provenance.manual()), 1.0)), base.createdAt());

        assertThat(twoValues.contentHash()).isNotEqualTo(oneValue.contentHash());
        assertThat(emptyUnit.contentHash()).isNotEqualTo(noUnit.contentHash());
    }

    @Test
    void identicalFilesJoinTheirOwnGroupBeforeANearMatch() {
        ImageDeduplicator deduplicator = new ImageDeduplicator(6);
        ImageDeduplicator.Candidate first = candidate("x", 0b0000L, 100);
        ImageDeduplicator.Candidate second = candidate("y", 0b1111_1111L, 400);
        ImageDeduplicator.Candidate nearFirstButSameFileAsSecond = candidate("y", 0b0001L, 400);

        List<ImageDeduplicator.Unique> unique = deduplicator.dedupe(List.of(first, second,
                nearFirstButSameFileAsSecond));

        assertThat(unique).hasSize(2);
        assertThat(unique.get(1).sourceUrls()).hasSize(2);
    }

    @Test
    void glassPhoneCasesAreCases() {
        assertThat(AttributeCatalog.forProductType("glass phone case")).contains("magsafeRing", "cameraLip");
        assertThat(AttributeCatalog.forProductType("glass screen protector")).contains("hardness");
    }

    private static ImageDeduplicator.Candidate candidate(String sha, long phash, int width) {
        return new ImageDeduplicator.Candidate(new ImageBlob(new byte[] {1}, "image/jpeg"),
                new ImageFingerprint(sha, phash, width, 10), URI.create("https://cdn/" + sha + width + phash),
                null, "s");
    }
}
