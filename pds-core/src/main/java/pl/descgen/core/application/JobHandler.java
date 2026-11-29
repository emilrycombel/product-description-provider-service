package pl.descgen.core.application;

import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobType;

/** Executes one job type. Returns the API path of the result. */
public interface JobHandler {

    JobType type();

    String handle(Job job);
}
