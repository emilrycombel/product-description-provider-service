package pl.descgen.core.description;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.JsonText;
import pl.descgen.core.product.ImageAnalysis;
import pl.descgen.core.product.ImageRole;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.testing.CoreWorld;

class RenderingAndValidationTest {

    private final AllegroDescriptionRenderer allegro = new AllegroDescriptionRenderer();
    private final DescriptionValidator validator = new DescriptionValidator();

    private static DescriptionSection twoColumn(String imageId) {
        return new DescriptionSection("feature.hardness", SectionKind.FEATURE, "hardness",
                List.of(new DescriptionItem.Text("<p>a</p>"), new DescriptionItem.Image(imageId)), List.of("hardness"));
    }

    @Test
    void rendersExactAllegroJson() {
        String json = allegro.render(List.of(twoColumn("img-1")), Map.of("img-1", "https://a.allegroimg.com/x.jpg"));

        assertThat(json).isEqualTo("{\"sections\":[{\"items\":[{\"type\":\"TEXT\",\"content\":\"<p>a</p>\"},"
                + "{\"type\":\"IMAGE\",\"url\":\"https://a.allegroimg.com/x.jpg\"}]}]}");
    }

    @Test
    void refusesImagesWithoutGalleryUrl() {
        assertThatThrownBy(() -> allegro.render(List.of(twoColumn("img-1")), Map.of()))
                .isInstanceOf(AllegroDescriptionRenderer.MissingGalleryUrlException.class)
                .hasMessageContaining("img-1");
    }

    @Test
    void estimatesSizeWithStandInUrls() {
        int withUrl = allegro.estimatedBytes(List.of(twoColumn("img-1")), Map.of("img-1", "u"));
        int estimated = allegro.estimatedBytes(List.of(twoColumn("img-1")), Map.of());

        assertThat(estimated - withUrl).isEqualTo(AllegroDescriptionRenderer.ESTIMATED_URL_LENGTH - 1);
    }

    @Test
    void escapesJson() {
        assertThat(JsonText.quote("a\"b\\c\n\r\t\b\f\u0001  "))
                .isEqualTo("\"a\\\"b\\\\c\\n\\r\\t\\b\\f\\u0001\\u2028\\u2029\"");
    }

    @Test
    void rendersHtmlWithLanguageAndColumns() {
        String html = new HtmlRenderer().render(List.of(twoColumn("img-1"),
                new DescriptionSection("intro", SectionKind.INTRO, null,
                        List.of(new DescriptionItem.Text("<h1>T</h1>")),
                        List.of())), "pl-PL", Map.of("img-1", URI.create("https://x/y.jpg?a=1&b=2")));

        assertThat(html).contains("<article lang=\"pl-PL\"", "display:flex", "src=\"https://x/y.jpg?a=1&amp;b=2\"",
                "data-image-id=\"img-1\"", "<section><h1>T</h1></section>");
        assertThat(new HtmlRenderer().render(List.of(twoColumn("img-9")), "pl-PL", Map.of())).contains("src=\"\"");
    }

    @Test
    void validDraftPasses() {
        StructuredData data = new CoreWorld().storeData("P", CoreWorld.GLASS,
                CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));

        assertThat(validator.validate(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"), data, Map.of()))
                .isEmpty();
    }

    @Test
    void reportsEveryRuleBroken() {
        CoreWorld world = new CoreWorld();
        StructuredData data = world.storeData("P", CoreWorld.GLASS, Map.of("sku", List.of("SKU-1"),
                "ean", List.of("5901234123457")));
        DescriptionSection bad = new DescriptionSection("a", SectionKind.OTHER, null, List.of(
                new DescriptionItem.Text(" "), new DescriptionItem.Image("img-1"), new DescriptionItem.Image("img-9")),
                List.of());
        DescriptionSection dup = new DescriptionSection("a", SectionKind.OTHER, null, List.of(
                new DescriptionItem.Text("<p>EAN 1234567890123 <b>SKU:</b> OTHER</p>")), List.of());
        Gpsr gpsr = new Gpsr(List.of(), List.of(), "<p>x</p>" + "y".repeat(5_000), null, null,
                Gpsr.VerificationStatus.INSUFFICIENT_DATA);

        List<String> violations = validator.validate(new DescriptionDraft("Krótki", List.of(bad, dup), gpsr, List.of()),
                data, Map.of());

        assertThat(violations).anyMatch(v -> v.contains("must have 1 or 2 items"))
                .anyMatch(v -> v.contains("empty text item"))
                .anyMatch(v -> v.contains("unknown image img-9"))
                .anyMatch(v -> v.contains("duplicate section key"))
                .anyMatch(v -> v.contains("plain text without HTML"))
                .anyMatch(v -> v.contains("characters; limit 5000"))
                .anyMatch(v -> v.contains("EAN-like number 1234567890123"))
                .anyMatch(v -> v.contains("SKU 'OTHER'"))
                .anyMatch(v -> v.contains("title has"));
    }

    @Test
    void rejectsUnrelatedImagesEmptyAndOversizedDescriptions() {
        CoreWorld world = new CoreWorld();
        StructuredData base = world.storeData("P", CoreWorld.GLASS, Map.of());
        StructuredData data = new StructuredData(base.id(), base.externalId(), base.version(), base.sourceBundleId(),
                base.categoryId(), base.facts(), List.of(), List.of(new ProductImage("img-1", "h", 0, 1, 1, List.of(),
                        "image/jpeg", new ImageAnalysis(ImageRole.UNRELATED, List.of()))), List.of(), Map.of(),
                base.createdAt());
        DescriptionSection huge = new DescriptionSection("big", SectionKind.OTHER, null,
                List.of(new DescriptionItem.Text("<p>" + "a".repeat(41_000) + "</p>")), List.of());

        assertThat(validator.validate(new DescriptionDraft("Szkło hartowane iPhone 16",
                List.of(twoColumn("img-1"), huge),
                CoreWorld.gpsr(), List.of()), data, Map.of()))
                .anyMatch(v -> v.contains("not allowed in the description"))
                .anyMatch(v -> v.contains("bytes; limit 40000"));
        assertThat(validator.validate(new DescriptionDraft("Szkło hartowane iPhone 16", List.of(), CoreWorld.gpsr(),
                List.of()), data, Map.of())).anyMatch(v -> v.contains("1 to 100 sections"));
    }

    @Test
    void sectionKeysAreValidated() {
        assertThatThrownBy(() -> new DescriptionSection("Bad Key", SectionKind.OTHER, null, List.of(), List.of()))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    void draftAndDescriptionHelpers() {
        DescriptionDraft draft = CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457");

        assertThat(draft.withExtraWarnings(List.of("w")).modelWarnings()).containsExactly("w");
        assertThat(draft.sections().get(0).texts()).hasSize(1);
    }
}
