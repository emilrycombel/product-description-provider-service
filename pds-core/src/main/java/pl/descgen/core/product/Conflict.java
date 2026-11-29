package pl.descgen.core.product;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Sources disagreed on a key.
 *
 * @param key           the key
 * @param candidates    every distinct value with its sources
 * @param resolvedValue value kept, or null when the key was left empty
 * @param resolution    how it was settled
 */
public record Conflict(String key, List<CandidateValue> candidates, @Nullable String resolvedValue,
        Resolution resolution) {

    /** How a conflict was settled. */
    public enum Resolution {
        SUPPLIER_PRIORITY,
        TEXT_OVER_IMAGE,
        UNRESOLVED
    }

    /**
     * One of the disagreeing values.
     *
     * @param value      the value
     * @param unit       its unit
     * @param provenance sources that gave it
     */
    public record CandidateValue(String value, @Nullable String unit, List<Provenance> provenance) {

        public CandidateValue {
            provenance = List.copyOf(provenance);
        }
    }

    public Conflict {
        candidates = List.copyOf(candidates);
    }
}
