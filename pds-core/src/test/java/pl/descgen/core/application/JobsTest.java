package pl.descgen.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.descgen.core.category.CategoryRecord;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.job.JobType;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.template.TemplateMode;
import pl.descgen.core.testing.CoreWorld;

class JobsTest {

    private final CoreWorld world = new CoreWorld().configured();

    private static JobRequest.GenerateDescription request(boolean polish) {
        return new JobRequest.GenerateDescription(null, "pl-PL", ModelSelection.NONE, polish, TemplateMode.NONE);
    }

    @Test
    void identicalRequestsShareAJobAndDifferentOnesConflict() {
        ExternalId id = ExternalId.of("P");
        JobTicket first = world.submitter.submit(JobType.GENERATE_DESCRIPTION, id, request(false));

        assertThat(world.submitter.submit(JobType.GENERATE_DESCRIPTION, id, request(false)))
                .isEqualTo(new JobTicket(first.jobId(), JobStatus.QUEUED, true));
        assertThatThrownBy(() -> world.submitter.submit(JobType.GENERATE_DESCRIPTION, id, request(true)))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.relatedId()).contains(first.jobId().toString()));
    }

    @Test
    void runnerFailsDomainErrorsAndUnexpectedErrors() {
        JobRunner throwing = new JobRunner(world.queue, List.of(new JobHandler() {
            @Override
            public JobType type() {
                return JobType.GENERATE_DESCRIPTION;
            }

            @Override
            public String handle(Job job) {
                throw new IllegalStateException("boom");
            }
        }), world.clock, 3, Duration.ofSeconds(1));
        JobTicket ticket = world.submitter.submit(JobType.GENERATE_DESCRIPTION, ExternalId.of("P"), request(false));

        assertThat(throwing.runNext()).isTrue();

        Job job = world.jobQueries.get(ticket.jobId());
        assertThat(job.status()).isEqualTo(JobStatus.FAILED);
        assertThat(job.error()).isNotNull();
        assertThat(job.error().code()).isEqualTo("INTERNAL_ERROR");
        assertThat(throwing.runNext()).isFalse();
    }

    @Test
    void runnerWithoutAHandlerFailsTheJob() {
        JobRunner empty = new JobRunner(world.queue, List.of(), world.clock, 3, Duration.ofSeconds(1));
        JobTicket ticket = world.submitter.submit(JobType.GENERATE_DESCRIPTION, ExternalId.of("P"), request(false));

        empty.runNext();

        assertThat(world.jobQueries.get(ticket.jobId()).error()).extracting("code").isEqualTo("NO_HANDLER");
    }

    @Test
    void transientFailuresStopAfterMaxAttempts() {
        world.storeData("P", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));
        JobRunner strict = new JobRunner(world.queue, List.of(world.description), world.clock, 1,
                Duration.ofSeconds(1));
        world.llm.failNextDescription = new pl.descgen.core.common.TransientFailureException("down");
        JobTicket ticket = world.descriptionService.submit(ExternalId.of("P"), request(false));

        strict.runNext();

        assertThat(world.jobQueries.get(ticket.jobId()).status()).isEqualTo(JobStatus.FAILED);
    }

    @Test
    void staleRunningJobsAreRequeued() {
        world.submitter.submit(JobType.GENERATE_DESCRIPTION, ExternalId.of("P"), request(false));
        world.queue.claimNext(world.clock.instant());
        world.clock.advance(Duration.ofMinutes(30));

        assertThat(world.runner.requeueStale(Duration.ofMinutes(10))).isEqualTo(1);
        assertThat(world.jobQueries.recent(10)).extracting(Job::status).containsExactly(JobStatus.QUEUED);
    }

    @Test
    void queriesValidateInput() {
        assertThatThrownBy(() -> world.jobQueries.get(UUID.randomUUID())).hasMessageContaining("not found");
        assertThatThrownBy(() -> world.jobQueries.recent(0)).hasMessageContaining("limit");
    }

    @Test
    void categoryImportReplacesTheTreeAndCleansUp() {
        world.dumpReader.records = List.of(new CategoryRecord("1", null, "Elektronika", false),
                new CategoryRecord("9", "1", "Nowa", true));

        JobTicket ticket = world.categoryAdmin.submitImport(
                new ByteArrayInputStream("[]".getBytes(StandardCharsets.UTF_8)));
        world.runner.runNext();

        Job job = world.jobQueries.get(ticket.jobId());
        assertThat(job.status()).isEqualTo(JobStatus.SUCCEEDED);
        assertThat(job.resultRef()).contains("inserted=1", "updated=0", "retired=3", "warnings=0");
        assertThat(world.staging.files).isEmpty();
        assertThat(world.categories.byId.get(CoreWorld.GLASS).retired()).isTrue();
    }

    @Test
    void emptyDumpsFailAndConcurrentImportsConflict() {
        JobTicket ticket = world.categoryAdmin.submitImport(new ByteArrayInputStream(new byte[0]));

        assertThatThrownBy(() -> world.categoryAdmin.submitImport(new ByteArrayInputStream(new byte[0])))
                .isInstanceOf(ConflictException.class);
        assertThat(world.staging.files).hasSize(1);
        world.runner.runNext();
        assertThat(world.jobQueries.get(ticket.jobId()).error()).extracting("code").isEqualTo("CATEGORY_DUMP_INVALID");
    }
}
