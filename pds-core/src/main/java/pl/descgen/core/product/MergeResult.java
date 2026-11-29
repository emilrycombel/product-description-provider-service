package pl.descgen.core.product;

import java.util.List;

/**
 * Output of {@link FactMerger}.
 *
 * @param facts           merged facts, sorted by key
 * @param conflicts       disagreements, sorted by key
 * @param warnings        human-readable problems for {@code validation_warnings}
 * @param droppedContext  number of CONTEXT facts dropped
 */
public record MergeResult(List<Fact> facts, List<Conflict> conflicts, List<String> warnings, int droppedContext) {

    public MergeResult {
        facts = List.copyOf(facts);
        conflicts = List.copyOf(conflicts);
        warnings = List.copyOf(warnings);
    }
}
