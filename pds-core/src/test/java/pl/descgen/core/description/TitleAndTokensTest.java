package pl.descgen.core.description;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TitleAndTokensTest {

    @Test
    void validTitle() {
        assertThat(TitleRules.violations("Szkło hartowane do iPhone 16 Pro 9H 2 szt.")).isEmpty();
    }

    @Test
    void titleLengthCountsCodePoints() {
        assertThat(TitleRules.length("Żółć 😀")).isEqualTo(6);
    }

    @Test
    void titleTooShortTooFewWordsAndEmoji() {
        assertThat(TitleRules.violations("Szkło 9H")).hasSize(2);
        assertThat(TitleRules.violations("Szkło hartowane ⭐ iPhone 16")).anyMatch(v -> v.contains("emoji"));
        assertThat(TitleRules.violations("a b " + "c".repeat(72))).anyMatch(v -> v.contains("76 characters"));
        assertThat(TitleRules.violations("")).anyMatch(v -> v.contains("0 words"));
    }

    @Test
    void emojiRanges() {
        assertThat(TitleRules.isEmoji(0x1F600)).isTrue();
        assertThat(TitleRules.isEmoji(0x2B50)).isTrue();
        assertThat(TitleRules.isEmoji(0xFE0F)).isTrue();
        assertThat(TitleRules.isEmoji('A')).isFalse();
    }

    @Test
    void protectedTokensAreExtractedWithoutHtml() {
        String html = "<p>Szkło <b>9H</b> o grubości 0,33 mm do iPhone 16 Pro, MagSafe i AluminaCore™. "
                + "EAN 5901234123457, 10 000 mAh, S24.</p>";

        assertThat(ProtectedTokens.extract(html)).containsKeys("9H", "0.33mm", "iPhone", "MagSafe", "AluminaCore™",
                "5901234123457", "S24");
    }

    @Test
    void polishThatKeepsTokensIsAccepted() {
        String original = "<p>Szkło 9H o grubości 0,33 mm do iPhone 16 Pro.</p>";
        String polished = "<p>Hartowane szkło 9H, grubość 0,33 mm, dla iPhone 16 Pro.</p>";

        assertThat(ProtectedTokens.differences(original, polished)).isEmpty();
    }

    @Test
    void polishThatChangesTokensIsReported() {
        String original = "<p>Szkło 9H, 0,33 mm, iPhone 16 Pro, AluminaCore™.</p>";
        String polished = "<p>Szkło 10H, 0,3 mm, iPhone 16, AluminaCore.</p>";

        assertThat(ProtectedTokens.differences(original, polished))
                .contains("lost '9H'", "added '10H'", "lost '0.33mm'", "lost 'AluminaCore™'");
    }
}
