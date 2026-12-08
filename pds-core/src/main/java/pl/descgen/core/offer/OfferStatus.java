package pl.descgen.core.offer;

/** Where the analysis of an offer version stands. */
public enum OfferStatus {
    /** Waiting for the audit to start. */
    QUEUED,
    /** The audit model is scoring the offer. */
    AUDITING,
    /** Scored; the optimization model is writing hints. */
    OPTIMIZING,
    /** Scored, with optimization hints. */
    DONE,
    /** A step failed; see the error. */
    FAILED;

    public boolean active() {
        return this == QUEUED || this == AUDITING || this == OPTIMIZING;
    }
}
