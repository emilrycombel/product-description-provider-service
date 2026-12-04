package pl.descgen.core.port.in;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import pl.descgen.core.llm.LlmConfiguration;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmImportReport;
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

    /** Endpoints, models and stage defaults, without API keys or header values. */
    LlmConfiguration exportConfiguration();

    /** Writes {@link #exportConfiguration()} to the stream in the file format; the stream stays open. */
    void exportTo(OutputStream out);

    /**
     * Imports a configuration. An import only adds: endpoints and models whose names are not here yet,
     * and defaults for stages without one. What is already here is kept as it is and listed in the
     * report, so an import never replaces or deletes anything. Every part is checked before anything is
     * written: a model on an endpoint that is neither here nor in the file, a default naming an unknown
     * model or one without the stage's capabilities, or a new endpoint whose provider needs an API key
     * the file does not carry refuses the whole file.
     */
    LlmImportReport importConfiguration(LlmConfiguration configuration);

    /** Reads a file in the export format and imports it as {@link #importConfiguration} does. */
    LlmImportReport importFrom(InputStream in);
}
