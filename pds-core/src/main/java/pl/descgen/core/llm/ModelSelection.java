package pl.descgen.core.llm;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * Per-request model overrides by stage. Stored with jobs; iteration order is stable (enum order),
 * so {@link #toString()} is usable in request hashes.
 *
 * @param requested model name per stage
 */
public record ModelSelection(Map<LlmStage, String> requested) {

    public static final ModelSelection NONE = new ModelSelection(Map.of());

    public ModelSelection {
        EnumMap<LlmStage, String> copy = new EnumMap<>(LlmStage.class);
        copy.putAll(requested);
        requested = Collections.unmodifiableMap(copy);
    }

    public static ModelSelection of(LlmStage stage, String model) {
        return new ModelSelection(Map.of(stage, model));
    }

    public Optional<String> requestedFor(LlmStage stage) {
        return Optional.ofNullable(requested.get(stage));
    }
}
