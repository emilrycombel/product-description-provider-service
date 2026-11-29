package pl.descgen.core.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import pl.descgen.core.common.DomainException;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobError;
import pl.descgen.core.job.JobType;
import pl.descgen.core.port.in.JobExecution;
import pl.descgen.core.port.out.JobQueue;

/**
 * Claims and runs jobs. Domain failures end the job; transient failures retry with exponential
 * backoff up to {@code maxAttempts}; anything else ends it as INTERNAL_ERROR.
 */
public final class JobRunner implements JobExecution {

    private static final Logger LOG = Logger.getLogger(JobRunner.class.getName());

    private final JobQueue queue;
    private final Map<JobType, JobHandler> handlers;
    private final Clock clock;
    private final int maxAttempts;
    private final Duration baseBackoff;

    public JobRunner(JobQueue queue, List<JobHandler> handlers, Clock clock, int maxAttempts, Duration baseBackoff) {
        this.queue = queue;
        this.handlers = new EnumMap<>(JobType.class);
        handlers.forEach(h -> this.handlers.put(h.type(), h));
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.baseBackoff = baseBackoff;
    }

    // Any handler failure must end as a recorded job error rather than kill the worker.
    @Override
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public boolean runNext() {
        Optional<Job> claimed = queue.claimNext(clock.instant());
        if (claimed.isEmpty()) {
            return false;
        }
        Job job = claimed.get();
        JobHandler handler = handlers.get(job.type());
        if (handler == null) {
            recorded(job, queue.fail(job, new JobError("NO_HANDLER", "no handler for " + job.type(), List.of()),
                    clock.instant()));
            return true;
        }
        try {
            String result = handler.handle(job);
            recorded(job, queue.succeed(job, result, clock.instant()));
        } catch (DomainException e) {
            recorded(job, queue.fail(job, new JobError(e.code(), String.valueOf(e.getMessage()), e.details()),
                    clock.instant()));
        } catch (TransientFailureException e) {
            JobError error = new JobError("TRANSIENT_FAILURE", String.valueOf(e.getMessage()), List.of());
            recorded(job, job.attempts() >= maxAttempts
                    ? queue.fail(job, error, clock.instant())
                    : queue.retry(job, error, nextRun(job.attempts())));
        } catch (RuntimeException e) {
            LOG.log(Level.SEVERE, "job " + job.id() + " failed unexpectedly", e);
            recorded(job, queue.fail(job, new JobError("INTERNAL_ERROR", e.getClass().getSimpleName(), List.of()),
                    clock.instant()));
        }
        return true;
    }

    private static void recorded(Job claim, boolean applied) {
        if (!applied) {
            LOG.warning(() -> "outcome of job " + claim.id() + " attempt " + claim.attempts()
                    + " dropped: the job was requeued and claimed again");
        }
    }

    @Override
    public int requeueStale(Duration olderThan) {
        return queue.requeueStale(clock.instant().minus(olderThan));
    }

    private Instant nextRun(int attempts) {
        long factor = 1L << Math.min(attempts, 10);
        return clock.instant().plus(baseBackoff.multipliedBy(factor));
    }
}
