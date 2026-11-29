package pl.descgen.core.common;

import java.util.List;

/** The caller sent something the domain rejects. Maps to HTTP 400. */
public final class InvalidInputException extends DomainException {

    private static final long serialVersionUID = 1L;

    public InvalidInputException(String message) {
        super("INVALID_INPUT", message);
    }

    public InvalidInputException(String code, String message) {
        super(code, message);
    }

    public InvalidInputException(String code, String message, List<String> details) {
        super(code, message, details);
    }

    public InvalidInputException(String code, String message, Throwable cause) {
        super(code, message, cause);
    }
}
