package pl.descgen.core.description;

import java.util.EnumMap;
import java.util.Map;
import pl.descgen.core.llm.LlmStage;

/**
 * How a description was produced.
 *
 * @param models        model name per stage used
 * @param polished      whether a polish pass was applied
 * @param fromTemplate  whether it was rendered from a collection template
 * @param repairTurns   number of repair turns needed (0 or 1)
 */
public record GenerationInfo(Map<LlmStage, String> models, boolean polished, boolean fromTemplate,
        int repairTurns) {

    public GenerationInfo {
        EnumMap<LlmStage, String> copy = new EnumMap<>(LlmStage.class);
        copy.putAll(models);
        models = Map.copyOf(copy);
    }
}
