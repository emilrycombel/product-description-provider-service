package pl.descgen.core.description;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HtmlPolicyTest {

    private final HtmlPolicy policy = new HtmlPolicy();

    @Test
    void acceptsTheAllegroWhitelist() {
        String html = "<h1>Szkło</h1><h2>⭐ Twardość 9H</h2><p><b>Cechy:</b> 9H &amp; więcej &#8211; &#x2013;</p>"
                + "<ul><li><b>A:</b> b</li></ul><ol><li>krok</li></ol>";

        assertThat(policy.violations(html)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "<h2><b>x</b></h2>|<b> is only allowed inside <p> or <li>",
        "<b>x</b>|<b> is only allowed inside <p> or <li>",
        "<p class=\"x\">a</p>|attributes are not allowed on <p>",
        "<P>a</P>|tag <P> must be lower case",
        "hello<p>a</p>|text outside of any tag",
        "<p><strong>a</strong></p>|tag <strong> is not allowed",
        "<p>a & b</p>|unescaped '&'",
        "<p>a > b</p>|unescaped '>'",
        "<p>a|unclosed <p>",
        "<li>a</li>|<li> must be inside <ul> or <ol>",
        "<ul><li><p>a</p></li></ul>|<p> must not be nested inside <li>",
        "<ul>text<li>a</li></ul>|text directly inside <ul>",
        "<p>a</h1>|unexpected </h1>",
        "<p>a <|unterminated tag",
        "<p><>a</p>|malformed tag",
        "<p><br></p>|tag <br> is not allowed",
    })
    void reportsViolations(String html, String expected) {
        assertThat(policy.violations(html)).anySatisfy(v -> assertThat(v).contains(expected));
    }

    @Test
    void unwindsToTheMatchingTagAfterAMismatch() {
        assertThat(policy.violations("<ul><li><b>a</li></ul>"))
                .anySatisfy(v -> assertThat(v).contains("unexpected </li>"))
                .noneSatisfy(v -> assertThat(v).contains("unclosed <ul>"));
    }

    @Test
    void capsTheNumberOfViolations() {
        assertThat(policy.violations("<x></x>".repeat(50))).hasSizeLessThanOrEqualTo(20);
    }
}
