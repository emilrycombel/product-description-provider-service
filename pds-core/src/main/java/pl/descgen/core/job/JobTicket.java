package pl.descgen.core.job;

import java.util.UUID;

/**
 * Answer to a submission.
 *
 * @param jobId  job to poll
 * @param status its state
 * @param reused true when an identical request was already queued, running or done
 */
public record JobTicket(UUID jobId, JobStatus status, boolean reused) {

    public static JobTicket of(Job job, boolean reused) {
        return new JobTicket(job.id(), job.status(), reused);
    }
}
