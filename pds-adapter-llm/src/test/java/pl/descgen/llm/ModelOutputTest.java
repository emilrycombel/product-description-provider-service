package pl.descgen.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.Gpsr;
import pl.descgen.core.description.SectionKind;
import pl.descgen.core.extraction.ImageReading;
import pl.descgen.core.product.FactSubject;
import pl.descgen.core.product.ImageRole;
import pl.descgen.core.product.Provenance;
import pl.descgen.core.product.SourceField;

class ModelOutputTest {

    @Test
    void parsesJsonInsideFencesAndProse() {
        assertThat(ModelOutput.parse("Sure!\n```json\n{\"a\": 1}\n```").get("a").asInt()).isEqualTo(1);
        assertThatThrownBy(() -> ModelOutput.parse(" ")).isInstanceOf(TransientFailureException.class);
        assertThatThrownBy(() -> ModelOutput.parse(null)).isInstanceOf(TransientFailureException.class);
        assertThatThrownBy(() -> ModelOutput.parse("no json")).hasMessageContaining("no JSON");
        assertThatThrownBy(() -> ModelOutput.parse("{\"a\": }")).hasMessageContaining("not valid JSON");
    }

    @Test
    void identityAndFacts() {
        assertThat(ModelOutput.identity(ModelOutput.parse(
                "{\"productType\":\"screen protector\",\"brand\":\" \",\"categoryKeywordsPl\":[\"szkło\",\"\"]}")))
                .satisfies(i -> {
                    assertThat(i.brand()).isNull();
                    assertThat(i.categoryKeywordsPl()).containsExactly("szkło");
                });
        assertThatThrownBy(() -> ModelOutput.identity(ModelOutput.parse("{}"))).hasMessageContaining("productType");

        var facts = ModelOutput.facts(ModelOutput.parse("{\"facts\":[{\"key\":\"color\",\"value\":\"black\","
                + "\"subject\":\"context\",\"confidence\":7},"
                        + "{\"key\":\"x\"},{\"key\":\"hardness\",\"value\":\"9H\"}]}"),
                snippet -> new Provenance("s", SourceField.DESCRIPTION, null, snippet, "pl"));
        assertThat(facts).hasSize(2);
        assertThat(facts.get(0).subject()).isEqualTo(FactSubject.CONTEXT);
        assertThat(facts.get(0).confidence()).isEqualTo(1.0);
        assertThat(facts.get(1).confidence()).isEqualTo(0.7);
        assertThat(ModelOutput.facts(ModelOutput.parse("{\"facts\": 3}"), s -> Provenance.manual())).isEmpty();
    }

    @Test
    void imageReadingDefaultsUnknownRoles() {
        ImageReading reading = ModelOutput.imageReading(ModelOutput.parse(
                "{\"role\":\"selfie\",\"depicts\":[\"glass\"],\"facts\":[{\"key\":\"color\",\"value\":\"black\","
                        + "\"subject\":\"CONTEXT\"}]}"), "sup", "img-2");

        assertThat(reading.analysis().role()).isEqualTo(ImageRole.PRODUCT_ONLY);
        assertThat(reading.facts().get(0).provenance().imageId()).isEqualTo("img-2");
        assertThat(reading.facts().get(0).provenance().field()).isEqualTo(SourceField.IMAGE);
    }

    @Test
    void categoryChoiceRejectsMalformedIds() {
        assertThat(ModelOutput.categoryChoice(ModelOutput.parse(
                "{\"categoryId\":\"257\",\"confidence\":0.8,\"reason\":\"r\"}")).categoryId()).isNotNull();
        assertThat(ModelOutput.categoryChoice(ModelOutput.parse("{\"categoryId\":\"no way!\"}")).categoryId())
                .isNull();
        assertThat(ModelOutput.polished(ModelOutput.parse("{\"texts\":[\"a\",\"b\"]}"))).containsExactly("a", "b");
        assertThat(ModelOutput.polished(ModelOutput.parse("{}"))).isEmpty();
    }

    @Test
    void descriptionWithMetaImagesAndGpsr() {
        DescriptionDraft draft = ModelOutput.description(ModelOutput.parse("""
                {"title": "Szkło hartowane do iPhone 16", "title_length": 99,
                 "description": {"sections": [
                   {"items": [{"type": "TEXT", "content": "<h1>A</h1>"}]},
                   {"items": [{"type": "TEXT", "content": "<p>B</p>"}, {"type": "IMAGE", "image_id": "img-1"}]},
                   {"items": [{"type": "IMAGE", "url": "img-2"}, {"type": "IMAGE"}]}]},
                 "section_meta": [
                   {"section_key": "Intro Section!", "kind": "INTRO"},
                   {"section_key": "intro-section", "kind": "feature", "feature_key": "hardness",
                    "source_facts": ["hardness"]}],
                 "gpsr": {"safety_information_pl": "Uwaga.", "verification_status": "SOURCE_BASED",
                          "manufacturer": {"name": "Spigen", "address": "Seoul"}, "responsible_person_eu": {}},
                 "validation_warnings": ["w"]}
                """));

        assertThat(draft.sections()).extracting(s -> s.sectionKey())
                .containsExactly("intro-section", "intro-section-2", "section-3");
        assertThat(draft.sections().get(1).kind()).isEqualTo(SectionKind.FEATURE);
        assertThat(draft.sections().get(1).featureKey()).isEqualTo("hardness");
        assertThat(draft.sections().get(2).kind()).isEqualTo(SectionKind.FEATURE);
        assertThat(draft.sections().get(2).items()).containsExactly(new DescriptionItem.Image("img-2"),
                new DescriptionItem.Image("missing-image-id"));
        assertThat(draft.gpsr().verificationStatus()).isEqualTo(Gpsr.VerificationStatus.SOURCE_BASED);
        assertThat(draft.gpsr().manufacturer()).isEqualTo(new Gpsr.Party("Spigen", "Seoul", null));
        assertThat(draft.gpsr().responsiblePersonEu()).isNull();
        assertThat(draft.modelWarnings()).containsExactly("w");
    }

    @Test
    void descriptionWithoutStructureStillParses() {
        DescriptionDraft draft = ModelOutput.description(ModelOutput.parse("{\"title\": \"x\"}"));

        assertThat(draft.sections()).isEmpty();
        assertThat(draft.gpsr().verificationStatus()).isEqualTo(Gpsr.VerificationStatus.INSUFFICIENT_DATA);
    }

    @Test
    void uniqueKeys() {
        Set<String> used = new HashSet<>();
        assertThat(ModelOutput.uniqueKey("...", 0, used)).isEqualTo("section-1");
        assertThat(ModelOutput.uniqueKey("x".repeat(90), 1, used)).hasSize(70);
    }

    @Test
    void failuresAreClassified() {
        RuntimeException timeout = new RuntimeException(new HttpTimeoutException("slow"));
        RuntimeException io = new RuntimeException("wrapped", new IOException("reset"));

        assertThat(Failures.translate("x", timeout)).isInstanceOf(TransientFailureException.class);
        assertThat(Failures.translate("x", io)).isInstanceOf(TransientFailureException.class);
        assertThat(Failures.translate("x", new RateLimitException("429")))
                .isInstanceOf(TransientFailureException.class);
        assertThat(Failures.translate("x", new NonRetriableTimeoutish("no"))).isInstanceOf(InvalidInputException.class);
        assertThat(Failures.translate("x", new IllegalStateException("x".repeat(400)))
                .getMessage()).hasSizeLessThan(400);
        TransientFailureException same = new TransientFailureException("t");
        assertThat(Failures.translate("x", same)).isSameAs(same);
        assertThat(List.of(Failures.isTransient(new IllegalArgumentException()))).containsExactly(false);
    }

    /** Named like LangChain4j's rate-limit exception. */
    static final class RateLimitException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        RateLimitException(String message) {
            super(message);
        }
    }

    /** Named like LangChain4j's non-retriable base exception. */
    static final class NonRetriableTimeoutish extends RuntimeException {
        private static final long serialVersionUID = 1L;

        NonRetriableTimeoutish(String message) {
            super(message);
        }
    }
}
