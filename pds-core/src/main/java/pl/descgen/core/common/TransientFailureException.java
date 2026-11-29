package pl.descgen.core.common;

/**
 * A failure worth retrying later: a timeout, HTTP 429 or 5xx from a model server, a network error.
 * Adapters throw it; the job runner retries with backoff.
 */
public final class TransientFailureException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public TransientFailureException(String message, Throwable cause) {
        super(message, cause);
    }

    public TransientFailureException(String message) {
        super(message);
    }
}
