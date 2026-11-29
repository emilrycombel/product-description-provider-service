package pl.descgen.core.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FactMergerTest {

    private final FactMerger merger = new FactMerger();

    private static ExtractedFact fact(String key, String value, String supplier, SourceField field,
            FactSubject subject) {
        return new ExtractedFact(key, value, null, subject, new Provenance(supplier, field, null, null, null), 0.8);
    }

    private static Fact only(MergeResult result, String key) {
        return result.facts().stream().filter(f -> f.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void collapsesEqualValuesAndBoostsConfidence() {
        MergeResult result = merger.merge(List.of(
                fact("hardness", "9H", "a", SourceField.DESCRIPTION, FactSubject.PRODUCT),
                fact("hardness", "9 H", "b", SourceField.TITLE, FactSubject.PRODUCT)), SupplierPriorities.NONE);

        assertThat(only(result, "hardness").values()).containsExactly("9H");
        assertThat(only(result, "hardness").provenance()).hasSize(2);
        assertThat(only(result, "hardness").confidence()).isEqualTo(0.9, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(result.conflicts()).isEmpty();
    }

    @Test
    void dropsContextFacts() {
        MergeResult result = merger.merge(List.of(
                fact("color", "black", "a", SourceField.IMAGE, FactSubject.CONTEXT)), SupplierPriorities.NONE);

        assertThat(result.facts()).isEmpty();
        assertThat(result.droppedContext()).isEqualTo(1);
    }

    @Test
    void textBeatsImages() {
        MergeResult result = merger.merge(List.of(
                fact("color", "transparent", "a", SourceField.DESCRIPTION, FactSubject.PRODUCT),
                fact("color", "clear", "x", SourceField.IMAGE, FactSubject.PRODUCT)), SupplierPriorities.NONE);

        assertThat(only(result, "color").firstValue()).isEqualTo("transparent");
        assertThat(result.conflicts()).singleElement()
                .extracting(Conflict::resolution).isEqualTo(Conflict.Resolution.TEXT_OVER_IMAGE);
        assertThat(result.warnings()).singleElement().asString().contains("images suggest");
    }

    @Test
    void supplierPriorityResolvesTextConflicts() {
        MergeResult result = merger.merge(List.of(
                fact("thickness", "0.33mm", "a", SourceField.DESCRIPTION, FactSubject.PRODUCT),
                fact("thickness", "0.4mm", "b", SourceField.DESCRIPTION, FactSubject.PRODUCT)),
                new SupplierPriorities(Map.of("b", 5)));

        assertThat(only(result, "thickness").firstValue()).isEqualTo("0.4mm");
        assertThat(result.conflicts().get(0).resolution()).isEqualTo(Conflict.Resolution.SUPPLIER_PRIORITY);
        assertThat(result.conflicts().get(0).resolvedValue()).isEqualTo("0.4mm");
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void imageOnlyConflictsUsePriorityToo() {
        MergeResult result = merger.merge(List.of(
                fact("edgeType", "2.5D", "a", SourceField.IMAGE, FactSubject.PRODUCT),
                fact("edgeType", "3D", "b", SourceField.IMAGE, FactSubject.PRODUCT)),
                new SupplierPriorities(Map.of("a", 1)));

        assertThat(only(result, "edgeType").firstValue()).isEqualTo("2.5D");
    }

    @Test
    void tiesLeaveTheKeyEmptyWithAWarning() {
        MergeResult result = merger.merge(List.of(
                fact("thickness", "0.33mm", "a", SourceField.DESCRIPTION, FactSubject.PRODUCT),
                fact("thickness", "0.4mm", "b",
                        SourceField.DESCRIPTION, FactSubject.PRODUCT)), SupplierPriorities.NONE);

        assertThat(result.facts()).isEmpty();
        assertThat(result.conflicts().get(0).resolution()).isEqualTo(Conflict.Resolution.UNRESOLVED);
        assertThat(result.conflicts().get(0).resolvedValue()).isNull();
        assertThat(result.warnings().get(0)).contains("'0.33mm' from a", "'0.4mm' from b");
    }

    @Test
    void multiValuedKeysAreUnionedAndSingleSourceValuesFlagged() {
        MergeResult result = merger.merge(List.of(
                fact("compatibleModels", "iPhone 16", "a", SourceField.TITLE, FactSubject.PRODUCT),
                fact("compatibleModels", "iPhone 16", "b", SourceField.TITLE, FactSubject.PRODUCT),
                fact("compatibleModels", "iPhone 16 Plus", "b", SourceField.TITLE, FactSubject.PRODUCT)),
                SupplierPriorities.NONE);

        assertThat(only(result, "compatibleModels").values()).containsExactly("iPhone 16", "iPhone 16 Plus");
        assertThat(result.warnings()).containsExactly("compatibleModels: 'iPhone 16 Plus' only from supplier b");
    }

    @Test
    void singleSupplierListsAreNotFlagged() {
        MergeResult result = merger.merge(List.of(
                fact("compatibleModels", "iPhone 16", "a", SourceField.TITLE, FactSubject.PRODUCT),
                fact("compatibleModels", "iPhone 16 Plus", "a", SourceField.TITLE, FactSubject.PRODUCT)),
                SupplierPriorities.NONE);

        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void normalizerTreatsSpellingsAsEqual() {
        assertThat(ValueNormalizer.normalize("0,33 mm", null)).isEqualTo(ValueNormalizer.normalize("0.33", "mm"));
        assertThat(ValueNormalizer.normalize("2.0 m", " ")).isEqualTo("2m");
        assertThat(ValueNormalizer.normalize("  Black   Glass ", null)).isEqualTo("black glass");
    }

    @Test
    void factHelpers() {
        Fact fact = new Fact("thickness", List.of("0.33"), "mm", List.of(), 1.0);

        assertThat(fact.displayValue()).isEqualTo("0.33 mm");
        assertThat(new Fact("c", List.of("a", "b"), null, List.of(), 1.0).displayValue()).isEqualTo("a, b");
        assertThat(FactKeys.isMultiValued("compatibleModels")).isTrue();
        assertThat(SourceField.IMAGE.isText()).isFalse();
    }
}
