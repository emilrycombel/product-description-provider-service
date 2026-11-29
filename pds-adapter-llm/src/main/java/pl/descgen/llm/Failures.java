package pl.descgen.llm;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.TransientFailureException;

/**
 * Maps client exceptions to the core's failure kinds by type name, so the mapping survives
 * LangChain4j reorganising its exception hierarchy between releases.
 */
final class Failures {

    /** Guards against cause cycles, which Throwable allows. */
    private static final int MAX_CAUSE_DEPTH = 32;

    private static final Set<String> TRANSIENT_MARKERS = Set.of("timeout", "ratelimit", "internalserver",
            "retriable", "serviceunavailable", "connect", "overloaded");

    private Failures() {
    }

    static RuntimeException translate(String what, RuntimeException error) {
        if (error instanceof TransientFailureException || error instanceof InvalidInputException) {
            return error;
        }
        if (isTransient(error)) {
            return new TransientFailureException(what + " failed temporarily: " + summary(error), error);
        }
        return new InvalidInputException("MODEL_CALL_FAILED", what + " failed: " + summary(error), error);
    }

    static boolean isTransient(Throwable error) {
        int depth = 0;
        for (@Nullable Throwable current = error; current != null && depth < MAX_CAUSE_DEPTH;
                current = current.getCause(), depth++) {
            if (current instanceof IOException || current instanceof HttpTimeoutException) {
                return true;
            }
            for (Class<?> type = current.getClass(); type != null; type = type.getSuperclass()) {
                String name = type.getSimpleName().toLowerCase(Locale.ROOT);
                if (name.startsWith("nonretriable")) {
                    return false;
                }
                if (TRANSIENT_MARKERS.stream().anyMatch(name::contains)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String summary(Throwable error) {
        String message = error.getMessage();
        String text = error.getClass().getSimpleName() + (message == null ? "" : ": " + message);
        return text.length() > 300 ? text.substring(0, 300) : text;
    }
}
