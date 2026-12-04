package pl.descgen.core.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ProbeResult;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.port.in.LlmAdministration;
import pl.descgen.core.port.out.LlmEndpointRepository;
import pl.descgen.core.port.out.LlmGateway;
import pl.descgen.core.port.out.LlmModelRepository;
import pl.descgen.core.port.out.StageDefaultRepository;

/** Manages endpoints, models and stage defaults, refusing deletes that would break references. */
public final class LlmAdminService implements LlmAdministration {

    private final LlmEndpointRepository endpoints;
    private final LlmModelRepository models;
    private final StageDefaultRepository defaults;
    private final LlmGateway llm;
    private final boolean allowKeysOverPlainHttp;

    public LlmAdminService(LlmEndpointRepository endpoints, LlmModelRepository models,
            StageDefaultRepository defaults, LlmGateway llm) {
        this(endpoints, models, defaults, llm, false);
    }

    /**
     * Admin service.
     *
     * @param allowKeysOverPlainHttp accept API keys for plain-http endpoints on other hosts, for a
     *                               trusted internal network only; off by default
     */
    public LlmAdminService(LlmEndpointRepository endpoints, LlmModelRepository models,
            StageDefaultRepository defaults, LlmGateway llm, boolean allowKeysOverPlainHttp) {
        this.endpoints = endpoints;
        this.models = models;
        this.defaults = defaults;
        this.llm = llm;
        this.allowKeysOverPlainHttp = allowKeysOverPlainHttp;
    }

    @Override
    public List<LlmEndpoint> endpoints() {
        return endpoints.list();
    }

    @Override
    public LlmEndpoint endpoint(String name) {
        return endpoints.find(name).orElseThrow(() -> new NotFoundException("endpoint", name));
    }

    @Override
    public LlmEndpoint saveEndpoint(LlmEndpoint endpoint) {
        Optional<LlmEndpoint> existing = endpoints.find(endpoint.name());
        LlmEndpoint toSave = endpoint
                .withApiKeyIfAbsent(existing.map(LlmEndpoint::apiKey).orElse(null))
                .withVersion(existing.map(e -> e.version() + 1).orElse(1));
        // checked after merging the stored key: changing only the URL to http must not leak it either
        if (toSave.sendsKeyInCleartext() && !allowKeysOverPlainHttp) {
            throw new InvalidInputException("API_KEY_OVER_HTTP", "endpoint '" + toSave.name()
                    + "' would send its API key unencrypted to " + toSave.baseUrl().getHost()
                    + "; use https, or set pds.llm.allow-api-keys-over-http on a trusted network");
        }
        endpoints.save(toSave);
        return toSave;
    }

    /** The save-time rule again at use time, for endpoints stored before it or while it was relaxed. */
    private LlmEndpoint usable(LlmEndpoint endpoint) {
        if (endpoint.sendsKeyInCleartext() && !allowKeysOverPlainHttp) {
            throw new InvalidInputException("API_KEY_OVER_HTTP", "endpoint '" + endpoint.name()
                    + "' would send its API key unencrypted; switch it to https");
        }
        return endpoint;
    }

    @Override
    public void deleteEndpoint(String name) {
        endpoint(name);
        List<LlmModel> users = models.listByEndpoint(name);
        if (!users.isEmpty()) {
            throw new ConflictException("ENDPOINT_IN_USE", "endpoint '" + name + "' is used by models "
                    + users.stream().map(LlmModel::name).toList(), name);
        }
        endpoints.delete(name);
    }

    @Override
    public List<String> remoteModels(String endpointName) {
        return llm.listRemoteModels(usable(endpoint(endpointName)));
    }

    @Override
    public List<LlmModel> models() {
        return models.list();
    }

    @Override
    public LlmModel model(String name) {
        return models.find(name).orElseThrow(() -> new NotFoundException("model", name));
    }

    @Override
    public LlmModel saveModel(LlmModel model) {
        if (endpoints.find(model.endpointName()).isEmpty()) {
            throw new InvalidInputException("UNKNOWN_ENDPOINT",
                    "endpoint '" + model.endpointName() + "' does not exist");
        }
        // the same rule as setStageDefault: a stage default must keep the capabilities its stage needs
        List<LlmStage> broken = defaults.findAll().entrySet().stream()
                .filter(e -> e.getValue().equals(model.name()))
                .map(Map.Entry::getKey)
                .filter(stage -> !model.supports(stage.requiredCapabilities()))
                .toList();
        if (!broken.isEmpty()) {
            throw new InvalidInputException("MISSING_CAPABILITY", "model '" + model.name()
                    + "' is the default for " + broken + " and would lose capabilities those stages need");
        }
        LlmModel toSave = model.withVersion(models.find(model.name()).map(m -> m.version() + 1).orElse(1));
        models.save(toSave);
        return toSave;
    }

    @Override
    public void deleteModel(String name) {
        model(name);
        List<LlmStage> stages = defaults.findAll().entrySet().stream()
                .filter(e -> e.getValue().equals(name))
                .map(Map.Entry::getKey)
                .toList();
        if (!stages.isEmpty()) {
            throw new ConflictException("MODEL_IN_USE", "model '" + name + "' is the default for " + stages, name);
        }
        models.delete(name);
    }

    @Override
    public ProbeResult probe(String modelName) {
        LlmModel model = model(modelName);
        return llm.probe(new ResolvedModel(model, usable(endpoint(model.endpointName()))));
    }

    @Override
    public Map<LlmStage, String> stageDefaults() {
        return defaults.findAll();
    }

    @Override
    public void setStageDefault(LlmStage stage, String modelName) {
        checkStageDefault(stage, modelName);
        defaults.set(stage, modelName);
    }

    @Override
    public void setStageDefaults(Map<LlmStage, Optional<String>> changes) {
        changes.forEach((stage, model) -> model.ifPresent(name -> checkStageDefault(stage, name)));
        changes.forEach((stage, model) -> model.ifPresentOrElse(name -> defaults.set(stage, name),
                () -> defaults.clear(stage)));
    }

    private void checkStageDefault(LlmStage stage, String modelName) {
        LlmModel model = models.find(modelName)
                .orElseThrow(() -> new InvalidInputException("UNKNOWN_MODEL",
                        "model '" + modelName + "' does not exist"));
        if (!model.supports(stage.requiredCapabilities())) {
            throw new InvalidInputException("MISSING_CAPABILITY",
                    "model '" + modelName + "' lacks " + stage.requiredCapabilities() + " needed by " + stage);
        }
    }

    @Override
    public void clearStageDefault(LlmStage stage) {
        defaults.clear(stage);
    }
}
