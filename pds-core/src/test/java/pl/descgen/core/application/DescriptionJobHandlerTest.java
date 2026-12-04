package pl.descgen.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.description.Description;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.port.in.DescriptionView;
import pl.descgen.core.template.CollectionTemplate;
import pl.descgen.core.template.TemplateMode;
import pl.descgen.core.testing.CoreWorld;

class DescriptionJobHandlerTest {

    private static final ExternalId FIRST = ExternalId.of("GLASS-IP16");
    private static final ExternalId SIBLING = ExternalId.of("GLASS-S24");

    private CoreWorld world;

    @BeforeEach
    void setUp() {
        world = new CoreWorld().configured();
        world.storeData(FIRST.value(), CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));
        world.storeData(SIBLING.value(), CoreWorld.GLASS,
                CoreWorld.glassFacts("Galaxy S24", "biały", "5901234123464"));
    }

    private static JobRequest.GenerateDescription request(boolean polish, TemplateMode mode) {
        return new JobRequest.GenerateDescription(null, "pl-PL", ModelSelection.NONE, polish, mode);
    }

    private Job generate(ExternalId id, JobRequest.GenerateDescription request) {
        JobTicket ticket = world.descriptionService.submit(id, request);
        world.runner.runNext();
        return world.jobQueries.get(ticket.jobId());
    }

    @Test
    void generatesPolishesAndCreatesATemplate() {
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
        world.llm.polishFunction = html -> html.replace("Pomaga chronić ekran.", "Skutecznie pomaga chronić ekran.");

        Job job = generate(FIRST, request(true, TemplateMode.AUTO));

        assertThat(job.status()).isEqualTo(JobStatus.SUCCEEDED);
        assertThat(job.resultRef()).isEqualTo("/api/v1/products/GLASS-IP16/description/versions/1");
        DescriptionView view = world.descriptionService.latest(FIRST);
        Description description = view.description();
        assertThat(view.stale()).isFalse();
        assertThat(description.language()).isEqualTo("pl-PL");
        assertThat(description.promptLabel()).isEqualTo("default-description@1");
        assertThat(description.generation().polished()).isTrue();
        assertThat(description.generation().models()).containsEntry(LlmStage.DESCRIPTION, "writer")
                .containsEntry(LlmStage.POLISH, "polisher");
        assertThat(description.sections().get(0).texts().get(0).html()).contains("Skutecznie");
        assertThat(description.templateId()).isNotNull();
        assertThat(world.templates.byId).hasSize(1);
        assertThat(description.titleLength()).isEqualTo(description.title().length());
    }

    @Test
    void siblingIsRenderedFromTheTemplateWithoutTheDescriptionModel() {
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
        generate(FIRST, request(false, TemplateMode.AUTO));
        long calls = world.llm.calls.stream().filter(c -> c.startsWith("description")).count();

        Job job = generate(SIBLING, request(false, TemplateMode.AUTO));

        assertThat(job.status()).isEqualTo(JobStatus.SUCCEEDED);
        Description sibling = world.descriptionService.latest(SIBLING).description();
        assertThat(sibling.generation().fromTemplate()).isTrue();
        assertThat(sibling.title()).contains("Galaxy S24").contains("biały");
        assertThat(sibling.sections().toString()).contains("5901234123464").doesNotContain("{{");
        assertThat(world.llm.calls.stream().filter(c -> c.startsWith("description")).count()).isEqualTo(calls);
        // the colour is filled in the right grammatical form, so no polish call is needed
        assertThat(world.llm.calls).noneMatch(c -> c.startsWith("polish:"));
    }

    @Test
    void siblingWithAColourThatIsNoPolishAdjectiveIsPolishedWhereTheColourChanged() {
        ExternalId midnight = ExternalId.of("GLASS-MIDNIGHT");
        ExternalId starlight = ExternalId.of("GLASS-STARLIGHT");
        world.storeData(midnight.value(), CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "Midnight",
                "5901234123457"));
        world.storeData(starlight.value(), CoreWorld.GLASS, CoreWorld.glassFacts("Galaxy S24", "Starlight",
                "5901234123464"));
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "Midnight", "5901234123457"));
        generate(midnight, request(false, TemplateMode.AUTO));

        generate(starlight, request(false, TemplateMode.AUTO));

        Description sibling = world.descriptionService.latest(starlight).description();
        assertThat(sibling.generation().fromTemplate()).isTrue();
        assertThat(sibling.title()).contains("Starlight");
        assertThat(world.llm.calls).anyMatch(c -> c.startsWith("polish:"));
    }

    @Test
    void forceNewRetiresTheOldTemplate() {
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
        generate(FIRST, request(false, TemplateMode.AUTO));
        world.llm.drafts.add(CoreWorld.glassDraft("Galaxy S24", "biały", "5901234123464"));

        generate(SIBLING, request(false, TemplateMode.FORCE_NEW));

        assertThat(world.templates.byId.values()).extracting(CollectionTemplate::retired).containsExactly(true, false);
        assertThat(world.templateAdmin.templates(10, 0)).hasSize(2);
    }

    @Test
    void templateModeNoneNeitherUsesNorCreatesTemplates() {
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));

        generate(FIRST, request(false, TemplateMode.NONE));

        assertThat(world.templates.byId).isEmpty();
        assertThat(world.descriptionService.latest(FIRST).description().templateId()).isNull();
    }

    @Test
    void repairsOnceThenFails() {
        DescriptionDraft bad = new DescriptionDraft("Etui",
                CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457").sections(), CoreWorld.gpsr(), List.of());
        world.llm.drafts.add(bad);
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));

        Job repaired = generate(FIRST, request(false, TemplateMode.NONE));

        assertThat(repaired.status()).isEqualTo(JobStatus.SUCCEEDED);
        assertThat(world.descriptionService.latest(FIRST).description().generation().repairTurns()).isEqualTo(1);
        assertThat(world.llm.descriptionInputs.get(1).repairErrors()).anyMatch(e -> e.contains("title"));
        assertThat(world.llm.descriptionInputs.get(1).previousDraft()).isEqualTo(bad);

        world.llm.drafts.add(bad);
        world.llm.drafts.add(bad);
        Job failed = generate(FIRST, new JobRequest.GenerateDescription(1, "pl-PL",
                ModelSelection.of(LlmStage.DESCRIPTION, "vision"), false, TemplateMode.NONE));

        assertThat(failed.status()).isEqualTo(JobStatus.FAILED);
        assertThat(failed.error()).isNotNull();
        assertThat(failed.error().code()).isEqualTo("DESCRIPTION_INVALID");
        assertThat(failed.error().details()).isNotEmpty();
    }

    @Test
    void transientFailuresAreRetriedWithBackoff() {
        world.llm.failNextDescription = new TransientFailureException("timeout");
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));

        Job first = generate(FIRST, request(false, TemplateMode.NONE));

        assertThat(first.status()).isEqualTo(JobStatus.QUEUED);
        assertThat(world.runner.runNext()).isFalse();
        world.clock.advance(Duration.ofSeconds(21));
        assertThat(world.runner.runNext()).isTrue();
        assertThat(world.jobQueries.get(first.id()).status()).isEqualTo(JobStatus.SUCCEEDED);
    }

    @Test
    void staleWhenStructuredDataChanges() {
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
        generate(FIRST, request(false, TemplateMode.NONE));

        world.structuredService.patchFacts(FIRST, Map.of("hardness", Optional.of(List.of("10H"))));

        DescriptionView view = world.descriptionService.version(FIRST, 1);
        assertThat(view.stale()).isTrue();
        assertThat(view.latestStructuredDataVersion()).isEqualTo(2);
    }

    @Test
    void resubmittingAfterNewDataRegeneratesInsteadOfReusingTheOldJob() {
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
        Job first = generate(FIRST, request(false, TemplateMode.NONE));
        JobTicket repeat = world.descriptionService.submit(FIRST, request(false, TemplateMode.NONE));
        assertThat(repeat.reused()).isTrue();
        assertThat(repeat.jobId()).isEqualTo(first.id());

        world.structuredService.patchFacts(FIRST, Map.of("hardness", Optional.of(List.of("10H"))));
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));
        JobTicket again = world.descriptionService.submit(FIRST, request(false, TemplateMode.NONE));
        world.runner.runNext();

        assertThat(again.reused()).isFalse();
        assertThat(again.jobId()).isNotEqualTo(first.id());
        assertThat(world.jobQueries.get(again.jobId()).status()).isEqualTo(JobStatus.SUCCEEDED);
        DescriptionView latest = world.descriptionService.latest(FIRST);
        assertThat(latest.description().structuredDataVersion()).isEqualTo(2);
        assertThat(latest.stale()).isFalse();
        JobRequest.GenerateDescription explicit =
                new JobRequest.GenerateDescription(2, "pl-PL", ModelSelection.NONE, false, TemplateMode.NONE);
        assertThat(world.descriptionService.submit(FIRST, explicit).jobId()).isEqualTo(again.jobId());
    }

    @Test
    void generatesWithoutACategoryUsingDefaultsAndNoTemplate() {
        ExternalId nocat = ExternalId.of("NOCAT");
        world.storeData(nocat.value(), null, CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));
        world.llm.drafts.add(CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457"));

        Job job = generate(nocat, request(false, TemplateMode.AUTO));

        assertThat(job.status()).isEqualTo(JobStatus.SUCCEEDED);
        Description description = world.descriptionService.latest(nocat).description();
        assertThat(description.promptLabel()).isEqualTo("default-description@1");
        assertThat(description.templateId()).isNull();
        assertThat(description.warnings()).contains(DescriptionJobHandler.NO_CATEGORY_WARNING);
        assertThat(world.templates.byId).isEmpty();
    }

    @Test
    void needsExistingData() {
        assertThatThrownBy(() -> world.descriptionService.submit(ExternalId.of("MISSING"),
                request(false, TemplateMode.AUTO))).hasMessageContaining("not found");
        assertThatThrownBy(() -> world.descriptionService.latest(ExternalId.of("MISSING")))
                .hasMessageContaining("not found");
        assertThatThrownBy(() -> world.descriptionService.version(FIRST, 9)).hasMessageContaining("not found");
    }
}
