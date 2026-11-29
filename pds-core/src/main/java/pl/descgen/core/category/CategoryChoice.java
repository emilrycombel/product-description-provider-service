package pl.descgen.core.category;

import org.jspecify.annotations.Nullable;

/**
 * The model's pick among candidates.
 *
 * @param categoryId picked candidate, or null if the model declined
 * @param confidence 0.0 to 1.0 as reported by the model
 * @param reason     one-line justification
 */
public record CategoryChoice(@Nullable CategoryId categoryId, double confidence, String reason) {
}
