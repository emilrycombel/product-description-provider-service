package pl.descgen.core.testing;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobError;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.job.JobType;
import pl.descgen.core.port.out.JobQueue;

/** Single-threaded job queue with the same rules as the database one. */
public final class InMemoryJobQueue implements JobQueue {

    public final Map<UUID, Job> jobs = new LinkedHashMap<>();
    private final Map<UUID, Instant> startedAt = new LinkedHashMap<>();

    @Override
    public void enqueue(Job job) {
        if (findActive(job.externalId(), job.type()).isPresent()) {
            throw new ConflictException("JOB_ALREADY_RUNNING", "active job exists", null);
        }
        jobs.put(job.id(), job);
    }

    @Override
    public boolean enqueueUnderClaim(Job job, Job claim) {
        if (!holds(claim)) {
            return false;
        }
        enqueue(job);
        return true;
    }

    @Override
    public Optional<Job> findActive(@Nullable ExternalId externalId, JobType type) {
        return jobs.values().stream()
                .filter(j -> j.type() == type && Objects.equals(j.externalId(), externalId) && j.status().active())
                .findFirst();
    }

    @Override
    public Optional<Job> findSucceeded(@Nullable ExternalId externalId, JobType type, String requestHash) {
        return jobs.values().stream()
                .filter(j -> j.type() == type && Objects.equals(j.externalId(), externalId)
                        && j.status() == JobStatus.SUCCEEDED && j.requestHash().equals(requestHash))
                .findFirst();
    }

    @Override
    public Optional<Job> claimNext(Instant now) {
        Optional<Job> next = jobs.values().stream()
                .filter(j -> j.status() == JobStatus.QUEUED && !j.runAfter().isAfter(now))
                .min(Comparator.comparing(Job::runAfter));
        next.ifPresent(j -> {
            Job running = with(j, JobStatus.RUNNING, j.resultRef(), j.error(), j.attempts() + 1, j.runAfter(), null);
            jobs.put(j.id(), running);
            startedAt.put(j.id(), now);
        });
        return next.map(j -> jobs.get(j.id()));
    }

    /** Whether the job still runs under this claim. */
    public boolean holds(Job claim) {
        Job j = jobs.get(claim.id());
        return j != null && j.status() == JobStatus.RUNNING && j.attempts() == claim.attempts();
    }

    @Override
    public boolean succeed(Job claim, String resultRef, Instant now) {
        if (!holds(claim)) {
            return false;
        }
        Job j = jobs.get(claim.id());
        jobs.put(j.id(), with(j, JobStatus.SUCCEEDED, resultRef, null, j.attempts(), j.runAfter(), now));
        return true;
    }

    @Override
    public boolean retry(Job claim, JobError error, Instant runAfter) {
        if (!holds(claim)) {
            return false;
        }
        Job j = jobs.get(claim.id());
        jobs.put(j.id(), with(j, JobStatus.QUEUED, null, error, j.attempts(), runAfter, null));
        return true;
    }

    @Override
    public boolean fail(Job claim, JobError error, Instant now) {
        if (!holds(claim)) {
            return false;
        }
        Job j = jobs.get(claim.id());
        jobs.put(j.id(), with(j, JobStatus.FAILED, null, error, j.attempts(), j.runAfter(), now));
        return true;
    }

    @Override
    public int requeueStale(Instant staleBefore) {
        int count = 0;
        for (Job j : List.copyOf(jobs.values())) {
            Instant started = startedAt.get(j.id());
            if (j.status() == JobStatus.RUNNING && started != null && started.isBefore(staleBefore)) {
                jobs.put(j.id(), with(j, JobStatus.QUEUED, null, j.error(), j.attempts(), staleBefore, null));
                count++;
            }
        }
        return count;
    }

    @Override
    public Optional<Job> find(UUID jobId) {
        return Optional.ofNullable(jobs.get(jobId));
    }

    @Override
    public List<Job> recent(int limit) {
        return jobs.values().stream().sorted(Comparator.comparing(Job::createdAt).reversed()).limit(limit).toList();
    }

    private static Job with(Job j, JobStatus status, @Nullable String resultRef, @Nullable JobError error,
            int attempts, Instant runAfter, @Nullable Instant finishedAt) {
        return new Job(j.id(), j.type(), j.externalId(), j.requestHash(), status, j.request(), resultRef, error,
                attempts, runAfter, j.createdAt(), finishedAt);
    }
}
