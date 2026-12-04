package pl.descgen.core.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryAssignment;
import pl.descgen.core.category.CategoryChoice;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.extraction.ProductIdentity;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.Provenance;
import pl.descgen.core.testing.CoreWorld;

class AssignerAndPolisherTest {

    private final CoreWorld world = new CoreWorld().configured();
    private final ResolvedModel model = world.modelResolver.resolve(LlmStage.CATEGORY, ModelSelection.NONE);
    private final ProductIdentity identity = new ProductIdentity("screen protector", "Spigen", null);

    @Test
    void picksOnlyFromCandidatesAndPrefersRememberedChoices() {
        world.assigner.remember(identity, CoreWorld.CASES);
        world.llm.categoryChoice = new CategoryChoice(CoreWorld.CASES, 0.8, "remembered");

        CategoryAssignment assignment = world.assigner.assign(identity, List.of(), "Szkło glass", "p", model);

        assertThat(assignment.categoryId()).isEqualTo(CoreWorld.CASES);
        assertThat(world.llm.candidateLists.get(0).get(0).id()).isEqualTo(CoreWorld.CASES);
    }

    @Test
    void addsTheAccessoryBranchOfCompatibleDevices() {
        CategoryId ps5 = CategoryId.of("315581");
        world.categories.add(new Category(ps5, CoreWorld.ROOT, "Akcesoria",
                "Elektronika > Konsole i automaty > Sony PlayStation 5 (PS5) > Akcesoria", true, false));
        ProductIdentity glass = new ProductIdentity("screen protector", "Spigen", null,
                List.of("szkło hartowane", "szkło ochronne na ekran"));
        world.llm.categoryChoice = new CategoryChoice(ps5, 0.9, "PS Portal accessories sit under PS5");
        List<Fact> portal = List.of(new Fact("compatibleModels", List.of("PlayStation Portal"), null,
                List.of(Provenance.manual()), 1.0));

        CategoryAssignment assignment = world.assigner.assign(glass, portal, "Szkło Spigen", "p", model);

        assertThat(assignment.categoryId()).isEqualTo(ps5);
        assertThat(world.llm.candidateLists.get(0)).extracting(Category::id)
                .containsSubsequence(CoreWorld.GLASS, ps5);
        world.assigner.assign(glass, List.of(), "Szkło Spigen", "p", model);
        assertThat(world.llm.candidateLists.get(1)).extracting(Category::id).doesNotContain(ps5);
    }

    @Test
    void rejectsPicksOutsideTheListAndEmptyCandidateLists() {
        world.llm.categoryChoice = new CategoryChoice(CoreWorld.PHONES, 0.99, "not a leaf");

        assertThat(world.assigner.assign(identity, List.of(), "glass", "p", model).needsReview()).isTrue();
        assertThat(world.assigner.assign(new ProductIdentity("zzz", null, null), List.of(), "qqq", "p", model)
                .reason()).contains("no matching categories");
        world.llm.categoryChoice = new CategoryChoice(null, 0.9, "declined");
        assertThat(world.assigner.assign(identity, List.of(), "glass", "p", model).categoryId()).isNull();
    }

    @Test
    void polishKeepsOriginalsWhenTokensOrHtmlChange() {
        List<DescriptionSection> sections = CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457").sections();
        ResolvedModel polishModel = world.modelResolver.resolve(LlmStage.POLISH, ModelSelection.NONE);
        DescriptionPolisher polisher = new DescriptionPolisher(world.llm);
        world.llm.polishFunction = html -> html.replace("9H", "10H").replace("<p>", "<p class=\"x\">");

        DescriptionPolisher.Outcome outcome = polisher.polish(sections, null, "p", "pl-PL", polishModel);

        assertThat(outcome.applied()).isEqualTo(0);
        assertThat(outcome.sections()).isEqualTo(sections);
        assertThat(outcome.warnings()).anyMatch(w -> w.contains("invalid HTML"));

        world.llm.polishFunction = html -> html.replace("9H", "10H");
        assertThat(polisher.polish(sections, Set.of("feature.hardness"), "p", "pl-PL", polishModel).warnings())
                .singleElement().asString().contains("changed protected tokens");
        assertThat(polisher.polish(sections, Set.of("nothing"), "p", "pl-PL", polishModel).applied()).isZero();
    }

    @Test
    void polishIsSkippedWhenTheModelReturnsTheWrongNumberOfTexts() {
        List<DescriptionSection> sections = CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457").sections();
        ResolvedModel polishModel = world.modelResolver.resolve(LlmStage.POLISH, ModelSelection.NONE);
        DescriptionPolisher polisher = new DescriptionPolisher(new pl.descgen.core.testing.FakeLlmGateway() {
            @Override
            public List<String> polish(List<String> htmlTexts, String systemPrompt, String language,
                    ResolvedModel m) {
                return List.of("only one");
            }
        });

        assertThat(polisher.polish(sections, null, "p", "pl-PL", polishModel).warnings())
                .singleElement().asString().contains("polish skipped");
    }
}
