package pl.descgen.core.llm;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * What an import of the models configuration changed.
 *
 * @param endpointsCreated endpoints that did not exist and were created
 * @param modelsCreated    models that did not exist and were created
 * @param defaultsSet      stage defaults set where the stage had none
 * @param kept             what the file had but this service already had and kept as it is
 * @param secretsToEnter   secrets of created endpoints the file did not carry, e.g. "openai: API key";
 *                         enter them by editing the endpoint
 */
public record LlmImportReport(
        List<String> endpointsCreated,
        List<String> modelsCreated,
        Map<LlmStage, String> defaultsSet,
        List<String> kept,
        List<String> secretsToEnter) {

    public LlmImportReport {
        endpointsCreated = List.copyOf(endpointsCreated);
        modelsCreated = List.copyOf(modelsCreated);
        Map<LlmStage, String> copy = new EnumMap<>(LlmStage.class);
        copy.putAll(defaultsSet);
        defaultsSet = Collections.unmodifiableMap(copy);
        kept = List.copyOf(kept);
        secretsToEnter = List.copyOf(secretsToEnter);
    }
}
