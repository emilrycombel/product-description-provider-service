package pl.descgen.core.common;

/** A referenced resource does not exist. Maps to HTTP 404. */
public final class NotFoundException extends DomainException {

    private static final long serialVersionUID = 1L;

    public NotFoundException(String what, String id) {
        super("NOT_FOUND", what + " '" + id + "' not found");
    }
}
