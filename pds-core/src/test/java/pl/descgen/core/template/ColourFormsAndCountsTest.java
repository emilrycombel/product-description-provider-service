package pl.descgen.core.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.description.SectionKind;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.testing.CoreWorld;

/** Colours become placeholders that keep their Polish grammatical form; counts are found by their unit. */
class ColourFormsAndCountsTest {

    private final CoreWorld world = new CoreWorld();
    private final Templatizer templatizer = new Templatizer();

    private static List<DescriptionSection> html(String html) {
        return List.of(new DescriptionSection("intro", SectionKind.INTRO, null,
                List.of(new DescriptionItem.Text(html)), List.of()));
    }

    private StructuredData data(String id, String colour, String pieces) {
        return world.storeData(id, CoreWorld.CASES, Map.of("compatibleModels", List.of("iPhone 16"),
                "color", List.of(colour), "piecesInPackage", List.of(pieces)));
    }

    private CollectionTemplate template(Templatizer.Result result) {
        return new CollectionTemplate(UUID.randomUUID(), "fp", 1, CoreWorld.CASES, UUID.randomUUID(),
                result.titleTemplate(), result.sections(), CoreWorld.gpsr(), result.placeholderKeys(),
                UUID.randomUUID(), false, Instant.now());
    }

    private static String text(TemplateRenderer.Rendered rendered) {
        return rendered.sections().get(0).texts().get(0).html();
    }

    @Test
    void colourFormsAndTheCountAreFilledForASiblingInTheRightGrammar() {
        StructuredData black = data("A", "czarny", "2");
        Templatizer.Result result = templatizer.templatise("Czarne etui do iPhone 16 2 szt.",
                html("<p>Etui w kolorze <b>czarnym</b>, czarna ramka. 2-pak, 2 sztuki. Krawędzie 2.5D, 1 x"
                        + " ściereczka.</p>"),
                black, VariantKeys.DEFAULTS);

        assertThat(result.refused()).isFalse();
        assertThat(result.titleTemplate())
                .isEqualTo("{{color:^e}} etui do {{compatibleModels}} {{piecesInPackage}} szt.");
        assertThat(result.sections().get(0).texts().get(0).html()).isEqualTo("<p>Etui w kolorze <b>{{color:ym}}</b>,"
                + " {{color:a}} ramka. {{piecesInPackage}}-pak, {{piecesInPackage}} sztuki. Krawędzie 2.5D, 1 x"
                + " ściereczka.</p>");
        assertThat(result.placeholderKeys()).contains("color", "piecesInPackage");

        TemplateRenderer.Rendered blue = new TemplateRenderer().render(template(result), data("B", "niebieski", "3"));

        assertThat(blue.complete()).isTrue();
        assertThat(blue.title()).isEqualTo("Niebieskie etui do iPhone 16 3 szt.");
        assertThat(text(blue)).isEqualTo("<p>Etui w kolorze <b>niebieskim</b>, niebieska ramka. 3-pak, 3 sztuki."
                + " Krawędzie 2.5D, 1 x ściereczka.</p>");
        assertThat(blue.needsPolish()).isEmpty();
    }

    @Test
    void aSiblingWhoseColourIsNoPolishAdjectiveCannotFillAForm() {
        Templatizer.Result result = templatizer.templatise("Etui do iPhone 16", html("<p>W kolorze czarnym.</p>"),
                data("A", "czarny", "1"), VariantKeys.DEFAULTS);

        TemplateRenderer.Rendered khaki = new TemplateRenderer().render(template(result), data("K", "khaki", "1"));

        assertThat(khaki.complete()).isFalse();
        assertThat(khaki.missingKey()).isEqualTo("color");
    }

    @Test
    void refusesColourFormsAndCountsItCannotFillSafely() {
        StructuredData black = data("A", "czarny", "2");

        assertThat(templatizer.templatise("Etui", html("<p>Wzór czarno-biały.</p>"), black, VariantKeys.DEFAULTS)
                .refusal()).contains("appears as 'czarno-biały'");
        assertThat(templatizer.templatise("ETUI CZARNE", html("<p>x</p>"), black, VariantKeys.DEFAULTS)
                .refusal()).contains("appears as 'CZARNE'");
        assertThat(templatizer.templatise("Etui", html("<p>czar<b>nym</b> kolorze</p>"), black, VariantKeys.DEFAULTS)
                .refusal()).contains("split by markup");
        assertThat(templatizer.templatise("Etui", html("<p>Zestaw 2 szkieł.</p>"), black, VariantKeys.DEFAULTS)
                .refusal()).contains("'2' (piecesInPackage) also appears without a unit");
        assertThat(templatizer.templatise("Etui 2 szkła", html("<p>x</p>"), black, VariantKeys.DEFAULTS)
                .refusal()).contains("without a unit");
        assertThat(templatizer.templatise("Etui czarny2", html("<p>x</p>"), black, VariantKeys.DEFAULTS)
                .refusal()).contains("appears as 'czarny2'");
        // the source colour as the second part of a compound would leave "czarno-" for a red sibling
        assertThat(templatizer.templatise("Etui czarno-białe", html("<p>x</p>"), data("W", "biały", "2"),
                VariantKeys.DEFAULTS).refusal()).contains("appears as 'czarno-białe'");
    }

    @Test
    void valuesThatAreNoAdjectiveOrCountStayPlainLiterals() {
        StructuredData plain = world.storeData("P", CoreWorld.CASES, Map.of("color", List.of("Midnight"),
                "piecesInPackage", List.of("2 szt.")));

        Templatizer.Result result = templatizer.templatise("Etui Midnight 2 szt.", html("<p>Kolor Midnight.</p>"),
                plain, VariantKeys.DEFAULTS);

        // the count stored with its unit is still located by its number
        assertThat(result.titleTemplate()).isEqualTo("Etui {{color}} {{piecesInPackage}} szt.");
        assertThat(new TemplateRenderer().render(template(result), plain).needsPolish()).containsExactly("intro");
    }

    @Test
    void aCountStoredWithItsUnitIsLocatedByItsNumberAndFilledWithoutADoubledUnit() {
        StructuredData two = data("A", "czarny", "2 szt.");
        Templatizer.Result result = templatizer.templatise("Etui 2 szt.", html("<p>2-pak, 2 sztuki.</p>"), two,
                VariantKeys.DEFAULTS);

        assertThat(result.titleTemplate()).isEqualTo("Etui {{piecesInPackage}} szt.");
        assertThat(result.sections().get(0).texts().get(0).html())
                .isEqualTo("<p>{{piecesInPackage}}-pak, {{piecesInPackage}} sztuki.</p>");

        TemplateRenderer.Rendered three = new TemplateRenderer().render(template(result), data("B", "biały", "3 szt."));
        assertThat(three.title()).isEqualTo("Etui 3 szt.");
        assertThat(text(three)).isEqualTo("<p>3-pak, 3 sztuki.</p>");
        TemplateRenderer.Rendered set = new TemplateRenderer().render(template(result), data("C", "biały", "zestaw"));
        assertThat(set.complete()).isFalse();
        assertThat(set.missingKey()).isEqualTo("piecesInPackage");
    }

    @Test
    void templatesMadeBeforeCountsHadUnitsKeepTheStoredValue() {
        // an older template replaced "2 szt." whole, so no unit follows its placeholder
        CollectionTemplate old = new CollectionTemplate(UUID.randomUUID(), "fp", 1, CoreWorld.CASES,
                UUID.randomUUID(), "Etui {{piecesInPackage}}", html("<p>W zestawie {{piecesInPackage}}.</p>"),
                CoreWorld.gpsr(), java.util.Set.of("piecesInPackage"), UUID.randomUUID(), false, Instant.now());

        TemplateRenderer.Rendered rendered = new TemplateRenderer().render(old, data("B", "biały", "3 szt."));

        assertThat(rendered.title()).isEqualTo("Etui 3 szt.");
        assertThat(text(rendered)).isEqualTo("<p>W zestawie 3 szt..</p>");
        assertThat(new TemplateRenderer().render(old, data("C", "biały", "zestaw")).complete()).isTrue();
    }

    @Test
    void adjectivesAreRegularPolishWordsOnly() {
        assertThat(PolishAdjective.of("Czarny")).hasValueSatisfying(a -> {
            assertThat(a.form("ym")).isEqualTo("czarnym");
            assertThat(a.formOf("czarnej")).contains("ej");
            assertThat(a.formOf("czarni")).isEmpty();
        });
        assertThat(PolishAdjective.of("ciemnoniebieski")).hasValueSatisfying(a ->
                assertThat(a.form("e")).isEqualTo("ciemnoniebieskie"));
        assertThat(PolishAdjective.of("jasnoszary")).hasValueSatisfying(a ->
                assertThat(a.form("ym")).isEqualTo("jasnoszarym"));
        assertThat(PolishAdjective.of("lawendowy")).isPresent();
        assertThat(PolishAdjective.of("niebieski")).hasValueSatisfying(a ->
                assertThat(a.form("ych")).isEqualTo("niebieskich"));
        List<String> notAdjectives = List.of("khaki", "navy", "grey", "ivory", "red", "Space Gray", "czarny/biały",
                "fuksja", "Burgundy", "mahogany", "snowy", "długi");
        for (String notOne : notAdjectives) {
            assertThat(PolishAdjective.of(notOne)).as(notOne).isEmpty();
        }
    }
}
