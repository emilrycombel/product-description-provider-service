package pl.descgen.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.descgen.core.category.CategoryRecord;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobError;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.job.JobType;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.port.out.JobQueue;
import pl.descgen.core.template.TemplateMode;
import pl.descgen.core.testing.CoreWorld;
import pl.descgen.core.testing.InMemoryJobQueue;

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

        Job failed = world.jobQueries.get(ticket.jobId());
        assertThat(failed.status()).isEqualTo(JobStatus.FAILED);
        assertThat(failed.error()).isNotNull();
        assertThat(failed.error().code()).isEqualTo("TRANSIENT_FAILURE");
        assertThat(failed.attempts()).isEqualTo(1);
    }

    @Test
    void outcomesOfSupersededClaimsAreDropped() {
        world.submitter.submit(JobType.GENERATE_DESCRIPTION, ExternalId.of("P"), request(false));
        Job first = world.queue.claimNext(world.clock.instant()).orElseThrow();
        world.clock.advance(Duration.ofMinutes(30));
        world.runner.requeueStale(Duration.ofMinutes(10));
        Job second = world.queue.claimNext(world.clock.instant()).orElseThrow();

        assertThat(world.queue.succeed(first, "/late", world.clock.instant())).isFalse();
        assertThat(world.queue.find(first.id()).orElseThrow().status()).isEqualTo(JobStatus.RUNNING);
        assertThat(world.queue.succeed(second, "/done", world.clock.instant())).isTrue();
    }

    @Test
    void identicalSubmissionsRacingTheInsertShareOneJob() {
        JobRequest request = request(false);
        JobSubmitter racing = new JobSubmitter(new RacingQueue(world.queue), world.ids, world.clock);

        JobTicket ticket = racing.submit(JobType.GENERATE_DESCRIPTION, ExternalId.of("P"), request);

        assertThat(ticket.reused()).isTrue();
        assertThat(world.queue.jobs).hasSize(1);
        assertThatThrownBy(() -> racing.submit(JobType.GENERATE_DESCRIPTION, ExternalId.of("P"), request(true)))
                .isInstanceOf(ConflictException.class);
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
        assertThat(job.resultRef()).isEqualTo("/api/v1/categories?inserted=1&updated=0&retired=3&warnings=0");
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
        // a bad dump cannot succeed on retry, so its upload is removed
        assertThat(world.staging.files).isEmpty();
    }

    @Test
    void followUpWorkIsQueuedOnceUnderItsIdAndOnlyUnderAHeldClaim() {
        Job claim = Job.queued(UUID.randomUUID(), JobType.AUDIT_OFFER, ExternalId.of("1"), "h",
                new JobRequest.AuditOffer(1), world.clock.instant());
        world.queue.enqueue(claim);
        Job held = world.queue.claimNext(world.clock.instant()).orElseThrow();
        UUID id = world.submitter.reserveId();
        JobRequest.OptimizeOffer request = new JobRequest.OptimizeOffer(1);

        // two attempts both find the id free; the second insert conflicts, yet both see the job queued
        JobSubmitter racing = new JobSubmitter(new RacingQueue(world.queue), world.ids, world.clock);
        assertThat(racing.submitAs(id, JobType.OPTIMIZE_OFFER, ExternalId.of("1"), request, held)).isTrue();
        assertThat(world.queue.find(id)).isPresent();
        assertThat(world.submitter.submitAs(id, JobType.OPTIMIZE_OFFER, ExternalId.of("1"), request, held)).isTrue();

        // another active job of that kind is a real conflict
        assertThatThrownBy(() -> world.submitter.submitAs(world.submitter.reserveId(), JobType.OPTIMIZE_OFFER,
                ExternalId.of("1"), request, held)).isInstanceOf(ConflictException.class);
        // an attempt that lost its claim queues nothing
        world.queue.fail(held, new JobError("BOOM", "failed", List.of()), world.clock.instant());
        UUID late = world.submitter.reserveId();
        assertThat(world.submitter.submitAs(late, JobType.OPTIMIZE_OFFER, ExternalId.of("2"), request, held))
                .isFalse();
        assertThat(world.queue.find(late)).isEmpty();
    }

    /** Hides the active job from the pre-check, as when a concurrent submit inserts it in between. */
    private static final class RacingQueue implements JobQueue {
        private final InMemoryJobQueue delegate;
        private boolean raced;
        private boolean racedById;

        RacingQueue(InMemoryJobQueue delegate) {
            this.delegate = delegate;
        }

        @Override
        public void enqueue(Job job) {
            if (!raced) {
                raced = true;
                delegate.enqueue(Job.queued(UUID.randomUUID(), job.type(), job.externalId(), job.requestHash(),
                        job.request(), job.createdAt()));
            }
            delegate.enqueue(job);
        }

        /** The first time, another attempt queues the same id just before this one. */
        @Override
        public boolean enqueueUnderClaim(Job job, Job claim) {
            if (!racedById) {
                racedById = true;
                delegate.enqueue(job);
            }
            return delegate.enqueueUnderClaim(job, claim);
        }

        @Override
        public Optional<Job> findActive(ExternalId externalId, JobType type) {
            return raced ? delegate.findActive(externalId, type) : Optional.empty();
        }

        @Override
        public Optional<Job> findSucceeded(ExternalId externalId, JobType type, String hash) {
            return delegate.findSucceeded(externalId, type, hash);
        }

        @Override
        public Optional<Job> claimNext(Instant now) {
            return delegate.claimNext(now);
        }

        @Override
        public boolean succeed(Job claim, String resultRef, Instant now) {
            return delegate.succeed(claim, resultRef, now);
        }

        @Override
        public boolean retry(Job claim, JobError error, Instant runAfter) {
            return delegate.retry(claim, error, runAfter);
        }

        @Override
        public boolean fail(Job claim, JobError error, Instant now) {
            return delegate.fail(claim, error, now);
        }

        @Override
        public int requeueStale(Instant staleBefore) {
            return delegate.requeueStale(staleBefore);
        }

        @Override
        public Optional<Job> find(UUID jobId) {
            return racedById ? delegate.find(jobId) : Optional.empty();
        }

        @Override
        public List<Job> recent(int limit) {
            return delegate.recent(limit);
        }
    }
}
