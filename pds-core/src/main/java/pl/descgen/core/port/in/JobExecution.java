package pl.descgen.core.port.in;

import java.time.Duration;

/** Drives background work; called by a scheduler in the bootstrap module. */
public interface JobExecution {

    /** Runs one due job if there is one; returns whether a job was run. */
    boolean runNext();

    /** Requeues RUNNING jobs older than the threshold (worker crashed). */
    int requeueStale(Duration olderThan);
}
