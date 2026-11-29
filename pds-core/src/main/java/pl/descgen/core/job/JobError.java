package pl.descgen.core.job;

import java.util.List;

/**
 * Why a job failed (or last failed before a retry).
 *
 * @param code    stable code, e.g. {@code DESCRIPTION_INVALID}
 * @param message one line
 * @param details e.g. validation violations
 */
public record JobError(String code, String message, List<String> details) {

    public JobError {
        details = List.copyOf(details);
    }
}
