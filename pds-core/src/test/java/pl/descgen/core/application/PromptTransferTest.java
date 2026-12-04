package pl.descgen.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.prompt.PromptBundle;
import pl.descgen.core.prompt.PromptImportReport;
import pl.descgen.core.prompt.PromptVersion;
import pl.descgen.core.testing.CoreWorld;

/** Prompt export and import: an import only adds, and refuses a file it could import only in part. */
class PromptTransferTest {

    private final CoreWorld world = new CoreWorld().configured();

    private static PromptBundle bundle(String name, LlmStage stage, boolean isDefault, List<String> bodies,
            List<CategoryId> categories) {
        List<PromptBundle.Version> versions = new java.util.ArrayList<>();
        for (int i = 0; i < bodies.size(); i++) {
            versions.add(new PromptBundle.Version(i + 1, bodies.get(i), null));
        }
        return new PromptBundle(name, stage, isDefault, versions, categories);
    }

    private List<String> bodies(String name) {
        return world.promptAdmin.versions(name).stream().map(PromptVersion::body).toList();
    }

    @Test
    void exportsEveryPromptWithItsVersionsOldestFirstAndItsCategories() {
        world.promptAdmin.create("glass", LlmStage.DESCRIPTION, false, "v1 text");
        world.promptAdmin.addVersion("glass", "v2 text");
        world.promptAdmin.assign(CoreWorld.GLASS, "glass");
        world.promptAdmin.assign(CoreWorld.CASES, "glass");

        List<PromptBundle> exported = world.promptAdmin.export();

        assertThat(exported).extracting(PromptBundle::name).isSorted().contains("glass");
        PromptBundle glass = exported.stream().filter(b -> "glass".equals(b.name())).findFirst().orElseThrow();
        assertThat(glass.versions()).extracting(PromptBundle.Version::body).containsExactly("v1 text", "v2 text");
        assertThat(glass.versions().get(0).createdAt()).isNotNull();
        assertThat(glass.categories()).containsExactly(CoreWorld.GLASS, CoreWorld.CASES);
        assertThat(glass.isDefault()).isFalse();

        world.promptAdmin.exportTo(new ByteArrayOutputStream());
        assertThat(world.promptFiles.written).isEqualTo(exported);
    }

    @Test
    void importCreatesAddsMissingVersionsDefaultsAndAssignments() {
        world.promptAdmin.create("glass", LlmStage.DESCRIPTION, false, "A");
        world.promptAdmin.addVersion("glass", "B");
        world.promptAdmin.addVersion("glass", "C");

        PromptImportReport report = world.promptAdmin.importPrompts(List.of(
                // current text "A" is old here: it comes back as the newest version
                bundle("glass", LlmStage.DESCRIPTION, false, List.of("B", "D", "A"),
                        List.of(CoreWorld.GLASS, CategoryId.of("missing"))),
                bundle("cases", LlmStage.DESCRIPTION, false, List.of("X", "Y"), List.of(CoreWorld.CASES))));

        assertThat(bodies("glass")).containsExactly("A", "B", "C", "D", "A");
        assertThat(bodies("cases")).containsExactly("X", "Y");
        assertThat(report.created()).containsExactly("cases");
        assertThat(report.versionsAdded()).isEqualTo(4);
        assertThat(report.defaults()).isEmpty();
        assertThat(report.assignments()).isEqualTo(2);
        assertThat(report.skippedCategories()).containsExactly("missing");
        assertThat(world.promptAdmin.effective(CoreWorld.CASES).version().promptName()).isEqualTo("cases");

        PromptImportReport again = world.promptAdmin.importPrompts(List.of(
                bundle("glass", LlmStage.DESCRIPTION, false, List.of("B", "D", "A"), List.of(CoreWorld.GLASS))));
        assertThat(again.versionsAdded()).isZero();
        assertThat(again.assignments()).isZero();
    }

    @Test
    void setsADefaultOnlyWhereTheStageHasNoneAndNeverMovesOne() {
        CoreWorld empty = new CoreWorld();
        PromptImportReport report = empty.promptAdmin.importPrompts(List.of(
                bundle("glass", LlmStage.DESCRIPTION, true, List.of("A"), List.of())));
        assertThat(report.defaults()).containsExactly("glass");
        assertThat(empty.promptAdmin.importPrompts(List.of(
                bundle("glass", LlmStage.DESCRIPTION, true, List.of("A"), List.of()))).defaults()).isEmpty();

        // the configured world has a default for every stage: a file may confirm it, not replace it
        assertThat(world.promptAdmin.importPrompts(List.of(
                bundle("default-polish", LlmStage.POLISH, true, List.of("Prompt for POLISH"), List.of())))
                .versionsAdded()).isZero();
        assertThatThrownBy(() -> world.promptAdmin.importPrompts(List.of(
                bundle("other", LlmStage.DESCRIPTION, true, List.of("x"), List.of()))))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("'default-description' is the default here");
        assertThat(world.promptAdmin.prompts()).extracting(p -> p.name()).doesNotContain("other");
    }

    @Test
    void neverMovesACategoryToAnotherPrompt() {
        world.promptAdmin.create("glass", LlmStage.DESCRIPTION, false, "A");
        world.promptAdmin.assign(CoreWorld.GLASS, "glass");

        assertThatThrownBy(() -> world.promptAdmin.importPrompts(List.of(
                bundle("cases", LlmStage.DESCRIPTION, false, List.of("X"), List.of(CoreWorld.GLASS)))))
                .isInstanceOf(ConflictException.class).hasMessageContaining("category 3 uses 'glass' here");
        assertThatThrownBy(() -> world.promptAdmin.importPrompts(List.of(
                bundle("a", LlmStage.DESCRIPTION, false, List.of("x"), List.of(CoreWorld.CASES)),
                bundle("b", LlmStage.DESCRIPTION, false, List.of("y"), List.of(CoreWorld.CASES)))))
                .hasMessageContaining("assigned to both 'a' and 'b'");
        assertThat(world.promptAdmin.prompts()).extracting(p -> p.name()).doesNotContain("cases", "a", "b");
        assertThat(world.promptAdmin.effective(CoreWorld.GLASS).version().promptName()).isEqualTo("glass");
    }

    @Test
    void refusesFilesItCouldImportOnlyInPartBeforeWritingAnything() {
        world.promptAdmin.create("glass", LlmStage.DESCRIPTION, false, "A");
        PromptBundle fine = bundle("new-one", LlmStage.DESCRIPTION, false, List.of("text"), List.of());

        assertThatThrownBy(() -> world.promptAdmin.importPrompts(List.of()))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("no prompts");
        assertThatThrownBy(() -> world.promptAdmin.importPrompts(List.of(fine, fine)))
                .hasMessageContaining("appears twice");
        assertThatThrownBy(() -> world.promptAdmin.importPrompts(List.of(fine,
                bundle("empty", LlmStage.DESCRIPTION, false, List.of(), List.of()))))
                .hasMessageContaining("no versions");
        assertThatThrownBy(() -> new CoreWorld().promptAdmin.importPrompts(List.of(
                bundle("d1", LlmStage.POLISH, true, List.of("a"), List.of()),
                bundle("d2", LlmStage.POLISH, true, List.of("b"), List.of()))))
                .hasMessageContaining("two defaults for POLISH");
        assertThatThrownBy(() -> world.promptAdmin.importPrompts(List.of(fine,
                bundle("glass", LlmStage.POLISH, false, List.of("a"), List.of()))))
                .isInstanceOf(ConflictException.class).hasMessageContaining("is DESCRIPTION here but POLISH");
        assertThatThrownBy(() -> world.promptAdmin.importPrompts(List.of(
                bundle("pol", LlmStage.POLISH, false, List.of("a"), List.of(CoreWorld.GLASS)))))
                .hasMessageContaining("only DESCRIPTION prompts");
        assertThatThrownBy(() -> world.promptAdmin.importPrompts(List.of(fine,
                bundle("blank", LlmStage.DESCRIPTION, false, List.of(" "), List.of()))))
                .hasMessageContaining("prompt body");
        assertThatThrownBy(() -> world.promptAdmin.importPrompts(List.of(
                bundle("bad name!", LlmStage.DESCRIPTION, false, List.of("a"), List.of()))))
                .isInstanceOf(InvalidInputException.class);

        assertThat(world.promptAdmin.prompts()).extracting(p -> p.name()).doesNotContain("new-one");
    }

    @Test
    void importFromReadsTheFileFormat() {
        world.promptFiles.toRead.add(bundle("from-file", LlmStage.EXTRACTION, false, List.of("t"), List.of()));

        PromptImportReport report = world.promptAdmin.importFrom(new ByteArrayInputStream(new byte[0]));

        assertThat(report.created()).containsExactly("from-file");
        assertThat(bodies("from-file")).containsExactly("t");
    }
}
