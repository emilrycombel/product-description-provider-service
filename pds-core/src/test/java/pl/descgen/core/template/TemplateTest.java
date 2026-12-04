package pl.descgen.core.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.description.SectionKind;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.testing.CoreWorld;

class TemplateTest {

    private final CoreWorld world = new CoreWorld();
    private final Templatizer templatizer = new Templatizer();
    private final UUID prompt = UUID.randomUUID();

    private StructuredData glass(String id, List<String> models, String color, String ean) {
        return world.storeData(id, CoreWorld.GLASS, Map.of("productType", List.of("screen protector"),
                "brand", List.of("Spigen"), "compatibleModels", models, "color", List.of(color), "ean", List.of(ean),
                "hardness", List.of("9H")));
    }

    private static List<DescriptionSection> sections() {
        return List.of(
                new DescriptionSection("intro", SectionKind.INTRO, null, List.of(new DescriptionItem.Text(
                        "<h1>Szkło Spigen</h1><h2>Do iPhone 16, iPhone 16 Plus – czarny</h2><p>Twardość 9H.</p>")),
                        List.of()),
                new DescriptionSection("features", SectionKind.FEATURES, null, List.of(new DescriptionItem.Text(
                        "<p><b>Najważniejsze cechy:</b></p><ul><li><b>Kolor:</b> czarny</li>"
                                + "<li><b>EAN:</b> 5901234123457</li></ul>"), new DescriptionItem.Image("img-1")),
                        List.of()));
    }

    @Test
    void siblingsShareAFingerprintAndUnrelatedProductsDoNot() {
        Fingerprinter fingerprinter = new Fingerprinter();
        StructuredData a = glass("A", List.of("iPhone 16"), "czarny", "5901234123457");
        StructuredData b = glass("B", List.of("Galaxy S24"), "biały", "5901234123464");
        StructuredData c = world.storeData("C", CoreWorld.GLASS, Map.of("productType", List.of("case"),
                "brand", List.of("Spigen")));
        StructuredData noBrand = world.storeData("D", CoreWorld.GLASS, Map.of("productType", List.of("x")));

        Optional<String> fa = fingerprinter.fingerprint(a, VariantKeys.DEFAULTS, prompt, "pl-PL");
        assertThat(fa).isPresent().isEqualTo(fingerprinter.fingerprint(b, VariantKeys.DEFAULTS, prompt, "pl-PL"));
        assertThat(fingerprinter.fingerprint(c, VariantKeys.DEFAULTS, prompt, "pl-PL")).isNotEqualTo(fa);
        assertThat(fingerprinter.fingerprint(a, VariantKeys.DEFAULTS, UUID.randomUUID(), "pl-PL")).isNotEqualTo(fa);
        assertThat(fingerprinter.fingerprint(noBrand, VariantKeys.DEFAULTS, prompt, "pl-PL")).isEmpty();
        // a template is only reused for descriptions in the language it was written in
        assertThat(fingerprinter.fingerprint(a, VariantKeys.DEFAULTS, prompt, "en-GB")).isPresent().isNotEqualTo(fa);
    }

    @Test
    void templatisesAndRendersForASibling() {
        StructuredData a = glass("A", List.of("iPhone 16", "iPhone 16 Plus"), "czarny", "5901234123457");
        StructuredData b = glass("B", List.of("Galaxy S24"), "biały", "5901234123464");

        Templatizer.Result result = templatizer.templatise("Szkło hartowane do iPhone 16, iPhone 16 Plus czarny",
                sections(), a, VariantKeys.DEFAULTS);

        assertThat(result.refused()).isFalse();
        assertThat(result.titleTemplate()).isEqualTo("Szkło hartowane do {{compatibleModels}} {{color:y}}");
        assertThat(result.placeholderKeys()).containsExactlyInAnyOrder("compatibleModels", "color", "ean");
        CollectionTemplate template = new CollectionTemplate(UUID.randomUUID(), "fp", 1, CoreWorld.GLASS, prompt,
                result.titleTemplate(), result.sections(), CoreWorld.gpsr(), result.placeholderKeys(),
                UUID.randomUUID(), false, Instant.now());

        TemplateRenderer.Rendered rendered = new TemplateRenderer().render(template, b);

        assertThat(rendered.complete()).isTrue();
        assertThat(rendered.title()).isEqualTo("Szkło hartowane do Galaxy S24 biały");
        assertThat(rendered.sections().get(0).texts().get(0).html()).contains("Do Galaxy S24 – biały");
        assertThat(rendered.sections().get(1).texts().get(0).html()).contains("5901234123464").doesNotContain("{{");
        assertThat(rendered.sections().get(1).items().get(1)).isEqualTo(new DescriptionItem.Image("img-1"));
        // the colour forms are filled with correct grammar, so nothing needs a polish pass
        assertThat(rendered.needsPolish()).isEmpty();
        assertThat(template.retire().retired()).isTrue();
    }

    @Test
    void renderingStopsWhenASiblingLacksAValue() {
        StructuredData a = glass("A", List.of("iPhone 16"), "czarny", "5901234123457");
        StructuredData noColor = world.storeData("E", CoreWorld.GLASS, Map.of("compatibleModels", List.of("X1")));
        Templatizer.Result result = templatizer.templatise("Szkło hartowane do iPhone 16 czarny", sections(), a,
                VariantKeys.DEFAULTS);
        CollectionTemplate template = new CollectionTemplate(UUID.randomUUID(), "fp", 1, CoreWorld.GLASS, prompt,
                result.titleTemplate(), result.sections(), CoreWorld.gpsr(), result.placeholderKeys(),
                UUID.randomUUID(), false, Instant.now());

        TemplateRenderer.Rendered rendered = new TemplateRenderer().render(template, noColor);

        assertThat(rendered.complete()).isFalse();
        assertThat(rendered.missingKey()).isIn("color", "ean");
    }

    @Test
    void refusesAmbiguousTemplates() {
        StructuredData list = glass("A", List.of("iPhone 16", "iPhone 16 Plus"), "czarny", "5901234123457");
        StructuredData shortValue = glass("B", List.of("iPhone 16"), "x", "5901234123457");
        StructuredData insideWord = glass("C", List.of("iPhone 16"), "czarny", "5901234123457");
        StructuredData overlap = world.storeData("D", CoreWorld.GLASS, Map.of("color", List.of("czarny"),
                "compatibleModels", List.of("czarny mat")));

        assertThat(templatizer.templatise("Szkło do iPhone 16 i więcej", sections(), list, VariantKeys.DEFAULTS)
                .refusal()).contains("outside the full list");
        assertThat(templatizer.templatise("Szkło hartowane do iPhone 16", sections(), shortValue, VariantKeys.DEFAULTS)
                .refusal()).contains("too short");
        assertThat(templatizer.templatise("Szkło czarnyfoo do iPhone 16", sections(), insideWord, VariantKeys.DEFAULTS)
                .refusal()).contains("cannot fill");
        assertThat(templatizer.templatise("Szkło do iPhone 16X", sections(), insideWord, VariantKeys.DEFAULTS)
                .refusal()).contains("inside another word");
        assertThat(templatizer.templatise("Szkło {{x}} do iPhone 16", sections(), insideWord, VariantKeys.DEFAULTS)
                .refusal()).contains("placeholder syntax");
        assertThat(templatizer.templatise("Szkło czarny mat", sections(), overlap, VariantKeys.DEFAULTS)
                .refusal()).contains("overlap");
    }

    @Test
    void variantKeyNormalisation() {
        assertThat(VariantKeys.normalize(Set.of(" color ", "", "ean"))).containsExactlyInAnyOrder("color", "ean");
    }

    @Test
    void draftSectionsAreKeptInOrder() {
        DescriptionDraft draft = CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457");

        assertThat(draft.sections()).extracting(DescriptionSection::sectionKey)
                .containsExactly("intro", "features", "feature.hardness");
    }
}
