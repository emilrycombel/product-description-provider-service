package pl.descgen.core.common;

import java.util.List;

/**
 * Base of every expected failure. The {@link #code()} is stable and is what clients see in
 * problem responses and job errors.
 */
public abstract class DomainException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String code;
    private final List<String> details;

    protected DomainException(String code, String message) {
        this(code, message, List.of());
    }

    protected DomainException(String code, String message, List<String> details) {
        super(message);
        this.code = code;
        this.details = List.copyOf(details);
    }

    protected DomainException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.details = List.of();
    }

    public String code() {
        return code;
    }

    public List<String> details() {
        return details;
    }
}
