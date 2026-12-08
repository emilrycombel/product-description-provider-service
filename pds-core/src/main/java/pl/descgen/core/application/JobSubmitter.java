package pl.descgen.core.application;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.Hashing;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.job.JobType;
import pl.descgen.core.port.out.IdGenerator;
import pl.descgen.core.port.out.JobQueue;

/**
 * Idempotent submission: an identical request returns the active or finished job; a different
 * request while one is active is a conflict.
 */
public final class JobSubmitter {

    private final JobQueue queue;
    private final IdGenerator ids;
    private final Clock clock;

    public JobSubmitter(JobQueue queue, IdGenerator ids, Clock clock) {
        this.queue = queue;
        this.ids = ids;
        this.clock = clock;
    }

    public JobTicket submit(JobType type, @Nullable ExternalId externalId, JobRequest request) {
        String hash = Hashing.sha256Hex(type + "|" + externalId + "|" + request);
        Optional<Job> active = queue.findActive(externalId, type);
        if (active.isPresent()) {
            if (active.get().requestHash().equals(hash)) {
                return JobTicket.of(active.get(), true);
            }
            throw new ConflictException("JOB_ALREADY_RUNNING",
                    "a " + type + " job is already active" + (externalId == null ? "" : " for " + externalId),
                    active.get().id().toString());
        }
        Optional<Job> done = queue.findSucceeded(externalId, type, hash);
        if (done.isPresent()) {
            return JobTicket.of(done.get(), true);
        }
        Job job = Job.queued(ids.newId(), type, externalId, hash, request, clock.instant());
        try {
            queue.enqueue(job);
        } catch (ConflictException e) {
            // an identical request won the race between the check above and the insert
            Optional<Job> winner = queue.findActive(externalId, type);
            if (winner.isPresent() && winner.get().requestHash().equals(hash)) {
                return JobTicket.of(winner.get(), true);
            }
            throw e;
        }
        return JobTicket.of(job, false);
    }

    /** A new job id, for work that is linked to its job before the job is queued. */
    public UUID reserveId() {
        return ids.newId();
    }

    /**
     * Queues follow-up work of the job holding {@code claim} under an id chosen beforehand (see
     * {@link #reserveId}). Repeating it is safe: when a job with that id exists, including one queued
     * concurrently by another attempt, nothing more is queued. Requests are not deduplicated: the id is the
     * identity.
     *
     * @return true when the job exists afterwards; false when it did not and the claim is no longer held
     */
    public boolean submitAs(UUID id, JobType type, @Nullable ExternalId externalId, JobRequest request, Job claim) {
        if (queue.find(id).isPresent()) {
            return true;
        }
        String hash = Hashing.sha256Hex(type + "|" + externalId + "|" + request);
        try {
            return queue.enqueueUnderClaim(Job.queued(id, type, externalId, hash, request, clock.instant()), claim);
        } catch (ConflictException e) {
            // another attempt queued the same id first
            if (queue.find(id).isPresent()) {
                return true;
            }
            throw e;
        }
    }
}
