package pl.descgen.persistence;

import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.jspecify.annotations.Nullable;

/** Small conversions shared by the repositories. */
final class Sql {

    private static final String UNIQUE_VIOLATION = "23505";

    private Sql() {
    }

    static OffsetDateTime ts(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    static @Nullable OffsetDateTime tsOrNull(@Nullable Instant instant) {
        return instant == null ? null : ts(instant);
    }

    static Instant instant(OffsetDateTime value) {
        return value.toInstant();
    }

    static @Nullable Instant instantOrNull(@Nullable OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    /** True when the cause chain holds a PostgreSQL unique violation (after any exception translation). */
    /** Guards against cause cycles, which Throwable allows. */
    private static final int MAX_CAUSE_DEPTH = 32;

    static boolean isUniqueViolation(Throwable error) {
        int depth = 0;
        for (@Nullable Throwable current = error; current != null && depth < MAX_CAUSE_DEPTH;
                current = current.getCause(), depth++) {
            if (current instanceof SQLException sql && UNIQUE_VIOLATION.equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
