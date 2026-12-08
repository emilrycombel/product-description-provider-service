package pl.descgen.core.port.out;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobError;
import pl.descgen.core.job.JobType;

/** Durable job queue. Claims must be exclusive across instances (e.g. SKIP LOCKED). */
public interface JobQueue {

    /** Stores a queued job; an active job of the same product and type raises a ConflictException. */
    void enqueue(Job job);

    /**
     * Enqueues follow-up work only while {@code claim} is still held, in one transaction that locks the
     * claimed job's row, so an attempt that lost its claim cannot queue anything.
     *
     * @return false, enqueueing nothing, when the claim is no longer held
     */
    boolean enqueueUnderClaim(Job job, Job claim);

    Optional<Job> findActive(@Nullable ExternalId externalId, JobType type);

    Optional<Job> findSucceeded(@Nullable ExternalId externalId, JobType type, String requestHash);

    /** Atomically marks the next due job RUNNING, increments attempts and returns it. */
    Optional<Job> claimNext(Instant now);

    /*
     * The completion methods take the claim returned by claimNext. They apply only while the job is
     * still RUNNING under that claim (same attempt number) and return false otherwise, so a worker
     * whose job was requeued as stale and claimed again cannot overwrite the newer attempt.
     */

    boolean succeed(Job claim, String resultRef, Instant now);

    /** Back to QUEUED, not before {@code runAfter}. */
    boolean retry(Job claim, JobError error, Instant runAfter);

    boolean fail(Job claim, JobError error, Instant now);

    /** RUNNING jobs whose worker died (started before {@code staleBefore}) go back to QUEUED. */
    int requeueStale(Instant staleBefore);

    Optional<Job> find(UUID jobId);

    List<Job> recent(int limit);
}
