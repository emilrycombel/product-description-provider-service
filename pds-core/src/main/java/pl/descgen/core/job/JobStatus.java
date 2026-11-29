package pl.descgen.core.job;

/** Job lifecycle. QUEUED and RUNNING are "active": at most one per product and type. */
public enum JobStatus {
    QUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED;

    public boolean active() {
        return this == QUEUED || this == RUNNING;
    }
}
