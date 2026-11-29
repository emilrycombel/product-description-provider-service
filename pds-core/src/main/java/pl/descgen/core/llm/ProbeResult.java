package pl.descgen.core.llm;

import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Outcome of a test call against a model.
 *
 * @param ok           whether a plain call succeeded
 * @param latencyMs    round-trip time of the plain call
 * @param working      capabilities that worked in the probe
 * @param errorMessage why it failed, if it did
 */
public record ProbeResult(boolean ok, long latencyMs, Set<Capability> working, @Nullable String errorMessage) {

    public ProbeResult {
        working = Set.copyOf(working);
    }
}
