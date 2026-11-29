package pl.descgen.core.port.in;

import java.util.List;
import java.util.UUID;
import pl.descgen.core.job.Job;

/** Job status for clients and the UI. */
public interface JobQueries {

    Job get(UUID jobId);

    List<Job> recent(int limit);
}
