package pl.descgen.core.description;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.testing.CoreWorld;

class TokensAndRulesEdgeCasesTest {

    @Test
    void unitsAndSignsArePartOfProtectedQuantities() {
        assertThat(ProtectedTokens.differences("<p>500 ml</p>", "<p>500 l</p>")).isNotEmpty();
        assertThat(ProtectedTokens.differences("<p>-20 °C</p>", "<p>20 °C</p>")).isNotEmpty();
        assertThat(ProtectedTokens.extract("<p>10-20 cm</p>")).containsKeys("10", "20cm").doesNotContainKey("-20cm");
    }

    @Test
    void markupAndRepeatedSpacesDoNotHideUnits() {
        assertThat(ProtectedTokens.differences("<p>500 <b></b>g</p>", "<p>500 <b></b>kg</p>")).isNotEmpty();
        assertThat(ProtectedTokens.differences("<p>500  g</p>", "<p>500 g</p>")).isEmpty();
        assertThat(ProtectedTokens.differences("<p>500&nbsp;g</p>", "<p>500 g</p>")).isEmpty();
    }

    @Test
    void emojiOutsideTheOldRangesAreRefused() {
        assertThat(TitleRules.isEmoji(0x231A)).isTrue();
        assertThat(TitleRules.isEmoji(0x200D)).isTrue();
        assertThat(TitleRules.isEmoji(0x2122)).isFalse();
        assertThat(TitleRules.isEmoji(0xAE)).isFalse();
        assertThat(TitleRules.violations("Zegarek ⌚ sportowy czarny")).contains("title must not contain emoji");
        assertThat(TitleRules.violations("Spigen® Ultra Hybrid™ etui")).isEmpty();
    }

    @Test
    void skuValuesAreReadThroughFormattingAndEscaping() {
        DescriptionValidator validator = new DescriptionValidator();
        StructuredData data = new CoreWorld().storeData("P", CoreWorld.GLASS, Map.of("sku", List.of("A&B-1")));

        assertThat(skuViolations(validator, data, "<p><b>SKU:</b> <b>A&amp;B-1</b></p>")).isEmpty();
        assertThat(skuViolations(validator, data, "<p>SKU: A&amp;B-1</p>")).isEmpty();
        assertThat(skuViolations(validator, data, "<p><b>SKU: </b>OTHER</p>")).hasSize(1);
    }

    private static List<String> skuViolations(DescriptionValidator validator, StructuredData data, String html) {
        DescriptionDraft draft = new DescriptionDraft("Szkło hartowane iPhone 16", List.of(new DescriptionSection(
                "intro", SectionKind.INTRO, null, List.of(new DescriptionItem.Text(html)), List.of())),
                CoreWorld.gpsr(), List.of());
        return validator.validate(draft, data, Map.of()).stream().filter(v -> v.contains("SKU")).toList();
    }
}
