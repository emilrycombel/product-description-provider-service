package pl.descgen.core.port.in;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ProbeResult;

/** Endpoints, models and stage defaults. */
public interface LlmAdministration {

    List<LlmEndpoint> endpoints();

    LlmEndpoint endpoint(String name);

    /** Creates or updates; an update without an API key keeps the stored key. */
    LlmEndpoint saveEndpoint(LlmEndpoint endpoint);

    void deleteEndpoint(String name);

    List<String> remoteModels(String endpointName);

    List<LlmModel> models();

    LlmModel model(String name);

    LlmModel saveModel(LlmModel model);

    void deleteModel(String name);

    ProbeResult probe(String modelName);

    Map<LlmStage, String> stageDefaults();

    void setStageDefault(LlmStage stage, String modelName);

    void clearStageDefault(LlmStage stage);

    /**
     * Sets or clears several stage defaults together. Every model is checked before any default
     * changes, so one bad choice changes nothing. Stages not in the map keep their default.
     *
     * @param changes stage to model name, or empty to clear it
     */
    void setStageDefaults(Map<LlmStage, Optional<String>> changes);
}
