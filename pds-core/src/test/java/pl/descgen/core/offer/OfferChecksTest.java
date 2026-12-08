package pl.descgen.core.offer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.RawJson;

class OfferChecksTest {

    private static final String MAIN = "https://a.allegroimg.com/original/main.jpg";
    private static final RawJson ANSWER = new RawJson("{}");
    private final OfferChecks checks = new OfferChecks();

    private static OfferAudit audit(int quality, Integer title, Integer description, Integer gallery,
            String classification) {
        return new OfferAudit(ANSWER, quality, title, description, gallery, classification, "KEEP",
                gallery == null ? "TEXT_ONLY" : "FULL_LISTING");
    }

    private static OfferContent content() {
        return new OfferContent("Szkło hartowane do iPhone 16 Pro", new RawJson("{\"sections\":[]}"),
                List.of(OfferImage.ofUrl(0, URI.create(MAIN)), OfferImage.inline(1, "abc", "image/png")), null, null,
                null, null, null, null, null);
    }

    private static OfferOptimization.Section text(String html) {
        return new OfferOptimization.Section(List.of(new OfferOptimization.Item("TEXT", html)));
    }

    @Test
    void auditScoresMustFollowTheFormulaAndTheThresholds() {
        assertThat(checks.audit(audit(74, 80, 70, null, "MINOR"))).isEmpty();
        assertThat(checks.audit(audit(72, 80, 70, 70, "MINOR"))).isEmpty();
        assertThat(checks.audit(audit(90, 80, 70, null, "GOOD"))).containsExactly(
                "quality_score 90 does not follow the TEXT_ONLY formula: expected 74 from title 80, description 70");
        assertThat(checks.audit(audit(50, 40, 40, 80, "NEEDS_IMPROVEMENT")).getFirst()).contains("gallery 80");
        assertThat(checks.audit(audit(40, null, null, null, "GOOD")))
                .containsExactly("classification GOOD does not match quality_score 40 (REWRITE)");
        // the declared scope picks the formula, and must agree with the gallery score
        assertThat(checks.audit(new OfferAudit(ANSWER, 55, 100, 100, 0, "NEEDS_IMPROVEMENT", "KEEP", "TEXT_ONLY")))
                .contains("score_scope TEXT_ONLY but gallery_score 0 given; the text formula applies",
                        "quality_score 55 does not follow the TEXT_ONLY formula: expected 100 from title 100, "
                                + "description 100");
        assertThat(checks.audit(new OfferAudit(ANSWER, 74, 80, 70, null, "MINOR", "KEEP", "FULL_LISTING")))
                .containsExactly("score_scope FULL_LISTING needs a gallery_score");
        assertThat(checks.audit(new OfferAudit(ANSWER, 74, 80, 70, null, "MINOR", "KEEP", "PARTIAL")))
                .containsExactly("score_scope PARTIAL is neither TEXT_ONLY nor FULL_LISTING");
        assertThat(OfferChecks.classification(85)).isEqualTo("GOOD");
        assertThat(OfferChecks.classification(84)).isEqualTo("MINOR");
        assertThat(OfferChecks.classification(69)).isEqualTo("NEEDS_IMPROVEMENT");
        assertThat(OfferChecks.classification(49)).isEqualTo("REWRITE");
    }

    @Test
    void proposalsMustKeepAllegroRules() {
        OfferOptimization fine = new OfferOptimization(ANSWER, "MULTIPLE_IMPROVEMENTS", "Szkło hartowane do iPhone 16",
                List.of(text("<h1>Szkło</h1><p>Opis</p>"), new OfferOptimization.Section(List.of(
                        new OfferOptimization.Item("IMAGE", MAIN), new OfferOptimization.Item("TEXT", "<p>a</p>")))));
        assertThat(checks.optimization(fine, content())).isEmpty();
        assertThat(checks.optimization(new OfferOptimization(ANSWER, "KEEP", null, null), content())).isEmpty();

        OfferOptimization broken = new OfferOptimization(ANSWER, "MULTIPLE_IMPROVEMENTS", "Za krótki",
                List.of(text("<div>x</div>"),
                        new OfferOptimization.Section(List.of()),
                        new OfferOptimization.Section(List.of(new OfferOptimization.Item("IMAGE", "sha256:abc"),
                                new OfferOptimization.Item("VIDEO", "x"),
                                new OfferOptimization.Item("TEXT", "<p>a</p>")))));
        List<String> found = checks.optimization(broken, content());
        assertThat(found).anyMatch(f -> f.startsWith("proposed title:"))
                .anyMatch(f -> f.startsWith("proposed description section 1:"))
                .contains("proposed description section 2 has 0 items; allowed 1 to 2",
                        "proposed description section 3 has 3 items; allowed 1 to 2",
                        "proposed description section 3: image sha256:abc is not one of the offer's gallery URLs",
                        "proposed description section 3: item type VIDEO is neither TEXT nor IMAGE");

        assertThat(checks.optimization(new OfferOptimization(ANSWER, "IMPROVE_DESCRIPTION", null, List.of()),
                content())).containsExactly("proposed description has 0 sections; allowed 1 to 100");
        List<OfferOptimization.Section> many = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            many.add(text("<p>" + "ą".repeat(200) + "</p>"));
        }
        assertThat(checks.optimization(new OfferOptimization(ANSWER, "IMPROVE_DESCRIPTION", null, many), content()))
                .contains("proposed description has 101 sections; allowed 1 to 100")
                .anyMatch(f -> f.startsWith("proposed description has ") && f.endsWith("bytes; allowed 40000"));
        assertThat(OfferChecks.bytes(List.of(text("<p>ą</p>"))))
                .isEqualTo("{\"sections\":[{\"items\":[{\"type\":\"TEXT\",\"content\":\"<p>ą</p>\"}]}]}"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
    }

    @Test
    void valuesValidateAndHashEveryField() {
        assertThatThrownBy(() -> new OfferImage(0, null, null, null)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> new OfferImage(0, URI.create(MAIN), "abc", "image/png"))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> OfferImage.ofUrl(-1, URI.create(MAIN))).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> new RawJson(" ")).isInstanceOf(InvalidInputException.class);
        assertThat(new RawJson("{}").toString()).isEqualTo("{}");
        assertThat(OfferStatus.AUDITING.active()).isTrue();
        assertThat(OfferStatus.DONE.active()).isFalse();
        assertThat(OfferStatus.FAILED.active()).isFalse();

        OfferContent base = content();
        List<OfferContent> variants = List.of(
                new OfferContent("Inny tytuł szkła", base.description(), base.images(), null, null, null, null, null,
                        null, null),
                new OfferContent(base.title(), new RawJson("{\"sections\":[{}]}"), base.images(), null, null, null,
                        null, null, null, null),
                new OfferContent(base.title(), base.description(), List.of(), null, null, null, null, null, null, null),
                new OfferContent(base.title(), base.description(), base.images(), "1", null, null, null, null, null,
                        null),
                new OfferContent(base.title(), base.description(), base.images(), null, ANSWER, null, null, null,
                        null, null),
                new OfferContent(base.title(), base.description(), base.images(), null, null, ANSWER, null, null,
                        null, null),
                new OfferContent(base.title(), base.description(), base.images(), null, null, null, ANSWER, null,
                        null, null),
                new OfferContent(base.title(), base.description(), base.images(), null, null, null, null, ANSWER,
                        null, null),
                new OfferContent(base.title(), base.description(), base.images(), null, null, null, null, null,
                        ExternalId.of("P"), 1),
                new OfferContent(base.title(), base.description(), base.images(), null, null, null, null, null,
                        ExternalId.of("P"), 2),
                // the same bytes sent as another media type
                new OfferContent(base.title(), base.description(), List.of(base.images().getFirst(),
                        OfferImage.inline(1, "abc", "image/jpeg")), null, null, null, null, null, null, null));
        assertThat(variants.stream().map(OfferContent::hash).distinct()).hasSize(variants.size())
                .doesNotContain(base.hash());
        assertThat(content().hash()).isEqualTo(base.hash());
    }
}
