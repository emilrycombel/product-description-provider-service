package pl.descgen.core.common;

import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** The request clashes with current state, e.g. a job already running. Maps to HTTP 409. */
public final class ConflictException extends DomainException {

    private static final long serialVersionUID = 1L;

    private final @Nullable String relatedId;

    public ConflictException(String code, String message, @Nullable String relatedId) {
        super(code, message);
        this.relatedId = relatedId;
    }

    public ConflictException(String code, String message, @Nullable String relatedId, Throwable cause) {
        super(code, message, cause);
        this.relatedId = relatedId;
    }

    public Optional<String> relatedId() {
        return Optional.ofNullable(relatedId);
    }
}
