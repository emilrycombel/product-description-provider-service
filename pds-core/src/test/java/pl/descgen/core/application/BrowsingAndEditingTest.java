package pl.descgen.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.category.CategoryNode;
import pl.descgen.core.category.CategoryRecord;
import pl.descgen.core.category.CategoryTreeBuilder;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.description.DescriptionSummary;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.product.StructuredDataSummary;
import pl.descgen.core.template.TemplateMode;
import pl.descgen.core.testing.CoreWorld;

/** Version histories, category browsing and edits, and saving stage defaults together. */
class BrowsingAndEditingTest {

    private static final ExternalId P = ExternalId.of("P");
    private final CoreWorld world = new CoreWorld().configured();

    @Test
    void historiesListEveryVersionNewestFirstWithCounts() {
        world.storeData("P", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));
        assertThat(world.descriptionService.versions(P)).isEmpty();

        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
        world.descriptionService.submit(P, new JobRequest.GenerateDescription(null, "pl-PL", ModelSelection.NONE,
                false, TemplateMode.NONE));
        world.runner.runNext();
        world.structuredService.setCategory(P, CoreWorld.CASES);

        List<StructuredDataSummary> data = world.structuredService.versions(P);
        assertThat(data).extracting(StructuredDataSummary::version).containsExactly(2, 1);
        assertThat(data.get(0).categoryId()).isEqualTo(CoreWorld.CASES);
        assertThat(data.get(1).facts()).isPositive();
        List<DescriptionSummary> descriptions = world.descriptionService.versions(P);
        assertThat(descriptions).singleElement().satisfies(d -> {
            assertThat(d.version()).isEqualTo(1);
            assertThat(d.structuredDataVersion()).isEqualTo(1);
            assertThat(d.promptLabel()).isEqualTo("default-description@1");
        });
        assertThat(world.descriptionService.latest(P).versionCount()).isEqualTo(1);

        assertThatThrownBy(() -> world.structuredService.versions(ExternalId.of("NONE")))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> world.descriptionService.versions(ExternalId.of("NONE")))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void browsesTheTreeWithChildCountsAncestorsAndSearch() {
        var admin = world.categoryAdmin;

        assertThat(admin.children(null)).extracting(n -> n.category().id()).containsExactly(CoreWorld.ROOT);
        assertThat(admin.children(null).get(0).children()).isEqualTo(1);
        assertThat(admin.children(CoreWorld.PHONES)).extracting(CategoryNode::children).containsOnly(0);
        assertThat(admin.ancestors(CoreWorld.GLASS)).extracting(Category::id)
                .containsExactly(CoreWorld.ROOT, CoreWorld.PHONES, CoreWorld.GLASS);
        assertThat(admin.search("etui", 10)).extracting(Category::id).containsExactly(CoreWorld.CASES);
        assertThat(admin.search("3", 10)).extracting(Category::id).contains(CoreWorld.GLASS);
        assertThat(admin.search("  ", 10)).isEmpty();
        admin.create(CategoryId.of("8"), CoreWorld.PHONES, "Ładowarki", true);
        assertThat(admin.search("ładowarki", 10)).extracting(Category::name).containsExactly("Ładowarki");
        assertThat(admin.search("e", 0)).hasSize(1);
        assertThat(admin.export()).hasSize(5);
        assertThatThrownBy(() -> admin.children(CategoryId.of("404"))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> admin.ancestors(CategoryId.of("404"))).isInstanceOf(NotFoundException.class);
    }

    @Test
    void createsCategoriesAndTurnsALeafParentIntoABranch() {
        CategoryId camera = CategoryId.of("330001");

        Category created = world.categoryAdmin.create(camera, CoreWorld.GLASS, "  Szkła na aparat ", true);

        assertThat(created.path()).endsWith("> Szkła na aparat");
        assertThat(created.leaf()).isTrue();
        assertThat(world.categoryAdmin.category(CoreWorld.GLASS).leaf()).isFalse();
        Category root = world.categoryAdmin.create(CategoryId.of("9"), null, "Dom", false);
        assertThat(root.path()).isEqualTo("Dom");
        world.categoryAdmin.create(CategoryId.of("91"), CategoryId.of("9"), "Kuchnia", true);
        assertThat(world.categoryAdmin.category(CategoryId.of("9")).leaf()).isFalse();

        assertThatThrownBy(() -> world.categoryAdmin.create(camera, null, "x", true))
                .isInstanceOf(ConflictException.class).hasMessageContaining("already exists");
        assertThatThrownBy(() -> world.categoryAdmin.create(CategoryId.of("5"), CategoryId.of("404"), "x", true))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> world.categoryAdmin.create(CategoryId.of("5"), null, " ", true))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> world.categoryAdmin.create(CategoryId.of("5"), null, "a > b", true))
                .hasMessageContaining("'>'");
        assertThatThrownBy(() -> world.categoryAdmin.create(CategoryId.of("5"), null, "x".repeat(251), true))
                .isInstanceOf(InvalidInputException.class);
        world.categoryAdmin.retire(CoreWorld.CASES);
        assertThatThrownBy(() -> world.categoryAdmin.create(CategoryId.of("5"), CoreWorld.CASES, "x", true))
                .hasMessageContaining("retired");
    }

    @Test
    void renamesUpdateEveryPathBelowAndLeafNeedsNoActiveChildren() {
        Category renamed = world.categoryAdmin.update(CoreWorld.PHONES, "Telefony", false);

        assertThat(renamed.path()).isEqualTo("Elektronika > Telefony");
        assertThat(world.categoryAdmin.category(CoreWorld.GLASS).path()).startsWith("Elektronika > Telefony > ");
        assertThat(world.categoryAdmin.category(CoreWorld.CASES).path()).startsWith("Elektronika > Telefony > ");
        assertThat(world.categoryAdmin.update(CoreWorld.ROOT, "Elektronika", false).path()).isEqualTo("Elektronika");
        world.categoryAdmin.update(CoreWorld.GLASS, "Szkła", true);
        assertThat(world.categoryAdmin.category(CoreWorld.GLASS).path()).isEqualTo("Elektronika > Telefony > Szkła");

        assertThatThrownBy(() -> world.categoryAdmin.update(CoreWorld.PHONES, "Telefony", true))
                .hasMessageContaining("cannot be a leaf");
        world.categoryAdmin.retire(CoreWorld.GLASS);
        world.categoryAdmin.retire(CoreWorld.CASES);
        assertThat(world.categoryAdmin.update(CoreWorld.PHONES, "Telefony", true).leaf()).isTrue();
    }

    @Test
    void retiresWholeSubtreesAndRestoresTopDown() {
        Category retired = world.categoryAdmin.retire(CoreWorld.PHONES);

        assertThat(retired.retired()).isTrue();
        assertThat(world.categoryAdmin.category(CoreWorld.GLASS).retired()).isTrue();
        assertThat(world.categoryAdmin.retire(CoreWorld.PHONES).retired()).isTrue();
        assertThatThrownBy(() -> world.categoryAdmin.restore(CoreWorld.GLASS)).hasMessageContaining("restore it first");
        assertThat(world.categoryAdmin.restore(CoreWorld.PHONES).retired()).isFalse();
        assertThat(world.categoryAdmin.restore(CoreWorld.GLASS).retired()).isFalse();
        assertThat(world.categoryAdmin.restore(CoreWorld.ROOT).retired()).isFalse();
        world.categories.add(new Category(CategoryId.of("7"), CategoryId.of("gone"), "Orphan", "Orphan", true, true));
        assertThat(world.categoryAdmin.restore(CategoryId.of("7")).retired()).isFalse();
        assertThat(world.categoryAdmin.update(CategoryId.of("7"), "Sierota", true).path()).isEqualTo("Sierota");
    }

    @Test
    void anExportedTreeReimportsWithItsRetiredCategories() {
        world.categoryAdmin.retire(CoreWorld.GLASS);
        List<CategoryRecord> dump = world.categoryAdmin.export().stream()
                .map(c -> new CategoryRecord(c.id().value(), c.parentId() == null ? null : c.parentId().value(),
                        c.name(), c.leaf(), c.retired()))
                .toList();
        world.categoryAdmin.restore(CoreWorld.GLASS);

        world.categories.replaceAll(new CategoryTreeBuilder().build(dump).categories(), CoreWorld.T0);

        assertThat(world.categoryAdmin.category(CoreWorld.GLASS).retired()).isTrue();
        assertThat(world.categoryAdmin.category(CoreWorld.CASES).retired()).isFalse();
    }

    @Test
    void renamesRebuildPathsFromParentsEvenWhenAnImportLeftThemStale() {
        // an import renamed the root to "X" and retired the child without touching its old path
        world.categories.add(new Category(CoreWorld.ROOT, null, "X", "X", false, false));
        world.categories.add(new Category(CoreWorld.PHONES, CoreWorld.ROOT, "Telefony i Akcesoria",
                "Elektronika > Telefony i Akcesoria", false, true));

        world.categoryAdmin.update(CoreWorld.ROOT, "Y", false);

        assertThat(world.categoryAdmin.category(CoreWorld.PHONES).path()).isEqualTo("Y > Telefony i Akcesoria");
        assertThat(world.categoryAdmin.category(CoreWorld.PHONES).retired()).isTrue();
        assertThat(world.categoryAdmin.category(CoreWorld.GLASS).path())
                .startsWith("Y > Telefony i Akcesoria > ");
    }

    @Test
    void restoringRebuildsThePathFromTheParentAsItIsNow() {
        // an import renamed the root to "X" and retired the omitted child, keeping its old path
        world.categories.add(new Category(CoreWorld.ROOT, null, "X", "X", false, false));
        world.categories.add(new Category(CoreWorld.PHONES, CoreWorld.ROOT, "Telefony i Akcesoria",
                "Elektronika > Telefony i Akcesoria", false, true));

        Category restored = world.categoryAdmin.restore(CoreWorld.PHONES);

        assertThat(restored.path()).isEqualTo("X > Telefony i Akcesoria");
        assertThat(world.categoryAdmin.category(CoreWorld.PHONES).path()).isEqualTo("X > Telefony i Akcesoria");
        Category below = world.categoryAdmin.create(CategoryId.of("6"), CoreWorld.PHONES, "Ładowarki", true);
        assertThat(below.path()).isEqualTo("X > Telefony i Akcesoria > Ładowarki");
    }

    @Test
    void restoringAChildTurnsALeafParentBackIntoABranch() {
        world.categoryAdmin.retire(CoreWorld.GLASS);
        world.categoryAdmin.retire(CoreWorld.CASES);
        world.categoryAdmin.update(CoreWorld.PHONES, "Telefony i Akcesoria", true);

        world.categoryAdmin.restore(CoreWorld.CASES);

        assertThat(world.categoryAdmin.category(CoreWorld.PHONES).leaf()).isFalse();
        assertThat(world.categoryAdmin.category(CoreWorld.CASES).retired()).isFalse();
        assertThat(world.categories.assignableLeaves()).extracting(Category::id).doesNotContain(CoreWorld.PHONES);
    }

    @Test
    void stageDefaultsAreSavedTogetherOrNotAtAll() {
        Map<LlmStage, Optional<String>> changes = new EnumMap<>(LlmStage.class);
        changes.put(LlmStage.DESCRIPTION, Optional.of("vision"));
        changes.put(LlmStage.POLISH, Optional.empty());
        changes.put(LlmStage.VISION, Optional.of("polisher"));

        assertThatThrownBy(() -> world.llmAdmin.setStageDefaults(changes)).hasMessageContaining("lacks");
        assertThat(world.llmAdmin.stageDefaults()).containsEntry(LlmStage.DESCRIPTION, "writer")
                .containsEntry(LlmStage.POLISH, "polisher");

        changes.remove(LlmStage.VISION);
        world.llmAdmin.setStageDefaults(changes);
        assertThat(world.llmAdmin.stageDefaults()).containsEntry(LlmStage.DESCRIPTION, "vision")
                .doesNotContainKey(LlmStage.POLISH).containsEntry(LlmStage.EXTRACTION, "vision");
    }
}
