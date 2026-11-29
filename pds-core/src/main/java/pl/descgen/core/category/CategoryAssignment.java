package pl.descgen.core.category;

import org.jspecify.annotations.Nullable;

/**
 * Outcome of category assignment.
 *
 * @param categoryId  chosen leaf, or null when a person has to choose
 * @param reason      why, in one line
 * @param needsReview true when the choice was not confident enough
 */
public record CategoryAssignment(@Nullable CategoryId categoryId, String reason, boolean needsReview) {

    public static CategoryAssignment manual(CategoryId id) {
        return new CategoryAssignment(id, "set by the caller", false);
    }

    public static CategoryAssignment unresolved(String reason) {
        return new CategoryAssignment(null, reason, true);
    }
}
