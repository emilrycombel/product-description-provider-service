package pl.descgen.core.description;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.testing.CoreWorld;

class DescriptionValidatorBranchesTest {

    private static final String TITLE = "Szkło hartowane iPhone 16";

    private final DescriptionValidator validator = new DescriptionValidator();
    private final StructuredData data = new CoreWorld().storeData("P", CoreWorld.GLASS, Map.of());

    private static DescriptionSection section(String key, DescriptionItem... items) {
        return new DescriptionSection(key, SectionKind.OTHER, null, List.of(items), List.of());
    }

    private static DescriptionItem text(String html) {
        return new DescriptionItem.Text(html);
    }

    private List<String> validate(List<DescriptionSection> sections, Gpsr gpsr) {
        return validator.validate(new DescriptionDraft(TITLE, sections, gpsr, List.of()), data, Map.of());
    }

    @Test
    void sectionStructureIsChecked() {
        List<String> violations = validate(List.of(
                section("a", text("<p>x</p>")),
                section("a", text("<p>y</p>")),
                section("b", text("<p>1</p>"), text("<p>2</p>"), text("<p>3</p>")),
                section("c"),
                section("d", text("   ")),
                section("e", new DescriptionItem.Image("img-404"))), CoreWorld.gpsr());

        assertThat(violations)
                .anyMatch(v -> v.contains("(a): duplicate section key"))
                .anyMatch(v -> v.contains("(b): must have 1 or 2 items, has 3"))
                .anyMatch(v -> v.contains("(c): must have 1 or 2 items, has 0"))
                .anyMatch(v -> v.contains("(d): empty text item"))
                .anyMatch(v -> v.contains("(e): unknown image img-404"));
    }

    @Test
    void tooManySectionsAreRejected() {
        List<DescriptionSection> sections = new ArrayList<>();
        for (int i = 0; i <= DescriptionValidator.MAX_SECTIONS; i++) {
            sections.add(section("s" + i, text("<p>x</p>")));
        }

        assertThat(validate(sections, CoreWorld.gpsr())).anyMatch(v -> v.contains("1 to 100 sections, has 101"));
    }

    @Test
    void gpsrTextMustBePlainAndShort() {
        Gpsr html = new Gpsr(List.of(), List.of(), "<b>Uwaga</b>", null, null, Gpsr.VerificationStatus.REQUIRES_REVIEW);
        Gpsr longText = new Gpsr(List.of(), List.of(), "a".repeat(DescriptionValidator.MAX_GPSR_CHARS + 1), null,
                null, Gpsr.VerificationStatus.REQUIRES_REVIEW);
        List<DescriptionSection> one = List.of(section("a", text("<p>x</p>")));

        assertThat(validate(one, html)).anyMatch(v -> v.contains("plain text without HTML"));
        assertThat(validate(one, longText)).anyMatch(v -> v.contains("characters; limit 5000"));
        assertThat(validate(one, CoreWorld.gpsr())).isEmpty();
    }
}
