package pl.descgen.core.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.InvalidInputException;

class CategoryTreeTest {

    private final CategoryTreeBuilder builder = new CategoryTreeBuilder();

    @Test
    void buildsFullPathsAndParents() {
        CategoryTreeBuilder.Result result = builder.build(List.of(
                new CategoryRecord("3", "2", "Szkła", true),
                new CategoryRecord("1", null, "Elektronika", false),
                new CategoryRecord("2", "1", "Telefony", false)));
        Map<String, Category> byId = result.categories().stream()
                .collect(Collectors.toMap(c -> c.id().value(), c -> c));

        assertThat(byId.get("3").path()).isEqualTo("Elektronika > Telefony > Szkła");
        assertThat(byId.get("3").parentId()).isEqualTo(CategoryId.of("2"));
        assertThat(byId.get("3").assignable()).isTrue();
        assertThat(byId.get("1").parentId()).isNull();
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void orphansBecomeRootsWithAWarning() {
        CategoryTreeBuilder.Result result = builder.build(List.of(new CategoryRecord("4", "99", "Sierota", true)));

        assertThat(result.categories().get(0).path()).isEqualTo("Sierota");
        assertThat(result.categories().get(0).parentId()).isNull();
        assertThat(result.warnings()).singleElement().asString().contains("unknown parent 99");
    }

    @Test
    void rejectsCyclesAndDuplicates() {
        assertThatThrownBy(() -> builder.build(List.of(new CategoryRecord("1", "2", "a", false),
                new CategoryRecord("2", "1", "b", false))))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("cycle");
        assertThatThrownBy(() -> builder.build(List.of(new CategoryRecord("1", null, "a", false),
                new CategoryRecord("1", null, "b", false))))
                .hasMessageContaining("duplicate category id 1");
    }

    @Test
    void nearestAncestorFindsTheClosestValue() {
        List<CategoryId> chain = List.of(CategoryId.of("3"), CategoryId.of("2"), CategoryId.of("1"));
        Map<CategoryId, String> values = Map.of(CategoryId.of("2"), "phones", CategoryId.of("1"), "root");

        Optional<NearestAncestor.Match<String>> match = NearestAncestor.find(chain,
                id -> Optional.ofNullable(values.get(id)));

        assertThat(match).hasValueSatisfying(m -> {
            assertThat(m.value()).isEqualTo("phones");
            assertThat(m.foundAt()).isEqualTo(CategoryId.of("2"));
            assertThat(m.depth()).isEqualTo(1);
        });
        assertThat(NearestAncestor.find(chain, id -> Optional.<String>empty())).isEmpty();
    }
}
