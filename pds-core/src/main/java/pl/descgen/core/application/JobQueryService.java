package pl.descgen.core.application;

import java.util.List;
import java.util.UUID;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.job.Job;
import pl.descgen.core.port.in.JobQueries;
import pl.descgen.core.port.out.JobQueue;

/** Read access to jobs. */
public final class JobQueryService implements JobQueries {

    static final int MAX_RECENT = 500;

    private final JobQueue queue;

    public JobQueryService(JobQueue queue) {
        this.queue = queue;
    }

    @Override
    public Job get(UUID jobId) {
        return queue.find(jobId).orElseThrow(() -> new NotFoundException("job", jobId.toString()));
    }

    @Override
    public List<Job> recent(int limit) {
        if (limit < 1 || limit > MAX_RECENT) {
            throw new InvalidInputException("limit must be 1 to " + MAX_RECENT);
        }
        return queue.recent(limit);
    }
}
