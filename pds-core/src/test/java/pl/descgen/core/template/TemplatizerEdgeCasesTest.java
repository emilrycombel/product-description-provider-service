package pl.descgen.core.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.description.SectionKind;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.testing.CoreWorld;

/** Inputs where a naive search-and-replace would produce a template that renders wrong text. */
class TemplatizerEdgeCasesTest {

    private final CoreWorld world = new CoreWorld();
    private final Templatizer templatizer = new Templatizer();

    private static List<DescriptionSection> html(String html) {
        return List.of(new DescriptionSection("intro", SectionKind.INTRO, null,
                List.of(new DescriptionItem.Text(html)), List.of()));
    }

    private StructuredData data(String id, Map<String, List<String>> facts) {
        return world.storeData(id, CoreWorld.CASES, facts);
    }

    @Test
    void refusesValuesThatAlsoAppearWithOtherCapitalisation() {
        // "navy blue" is no Polish adjective, so it is matched as written
        StructuredData blue = data("A", Map.of("color", List.of("navy blue")));

        Templatizer.Result result = templatizer.templatise("Navy blue case do telefonu",
                html("<p>Etui w kolorze navy blue.</p>"), blue, VariantKeys.DEFAULTS);

        assertThat(result.refusal()).contains("different capitalisation");
    }

    @Test
    void findsListMembersWrittenWithHtmlEscapes() {
        StructuredData models = data("B", Map.of("compatibleModels", List.of("A&B", "Cx1")));

        Templatizer.Result result = templatizer.templatise("Etui do telefonu", html("<p>Pasuje do A&amp;B.</p>"),
                models, VariantKeys.DEFAULTS);

        assertThat(result.refusal()).contains("'A&B' (compatibleModels) is mentioned outside the full list");
    }

    @Test
    void replacesOnlyVisibleTextNotTagNames() {
        StructuredData sku = data("C", Map.of("sku", List.of("h2")));

        Templatizer.Result result = templatizer.templatise("Etui h2 do telefonu", html("<h2>Etui h2</h2>"), sku,
                VariantKeys.DEFAULTS);

        assertThat(result.refused()).isFalse();
        assertThat(result.titleTemplate()).isEqualTo("Etui {{sku}} do telefonu");
        assertThat(result.sections().get(0).texts().get(0).html()).isEqualTo("<h2>Etui {{sku}}</h2>");
    }

    @Test
    void neverSearchesInsidePlaceholdersItJustWrote() {
        StructuredData tricky = data("D", Map.of("color", List.of("navy blue"), "sku", List.of("color")));

        Templatizer.Result result = templatizer.templatise("navy blue color case",
                html("<p>navy blue color</p>"), tricky, VariantKeys.DEFAULTS);

        assertThat(result.titleTemplate()).isEqualTo("{{color}} {{sku}} case");
        assertThat(result.sections().get(0).texts().get(0).html()).isEqualTo("<p>{{color}} {{sku}}</p>");
    }

    @Test
    void refusesValuesSplitByMarkup() {
        StructuredData navy = data("E", Map.of("color", List.of("navy blue")));

        Templatizer.Result result = templatizer.templatise("Etui do telefonu", html("<p>navy <b>blue</b></p>"),
                navy, VariantKeys.DEFAULTS);

        assertThat(result.refusal()).contains("split by markup");
    }
}
