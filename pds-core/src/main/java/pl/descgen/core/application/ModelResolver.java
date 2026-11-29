package pl.descgen.core.application;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelConfigurationException;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.port.out.LlmEndpointRepository;
import pl.descgen.core.port.out.LlmModelRepository;
import pl.descgen.core.port.out.StageDefaultRepository;

/**
 * Picks the model for a stage: the request's override, else the stage default, else the fallback
 * stage's default. Fails fast when nothing usable is configured.
 */
public final class ModelResolver {

    private final LlmModelRepository models;
    private final LlmEndpointRepository endpoints;
    private final StageDefaultRepository defaults;
    private final boolean allowKeysOverPlainHttp;

    public ModelResolver(LlmModelRepository models, LlmEndpointRepository endpoints,
            StageDefaultRepository defaults) {
        this(models, endpoints, defaults, false);
    }

    /**
     * Resolver.
     *
     * @param allowKeysOverPlainHttp same switch as in LlmAdminService; checked again at use time so
     *                               endpoints stored earlier, or while it was on, cannot leak keys
     */
    public ModelResolver(LlmModelRepository models, LlmEndpointRepository endpoints,
            StageDefaultRepository defaults, boolean allowKeysOverPlainHttp) {
        this.models = models;
        this.endpoints = endpoints;
        this.defaults = defaults;
        this.allowKeysOverPlainHttp = allowKeysOverPlainHttp;
    }

    public ResolvedModel resolve(LlmStage stage, ModelSelection selection) {
        String name = selection.requestedFor(stage)
                .or(() -> defaultFor(stage))
                .orElseThrow(() -> new ModelConfigurationException("NO_MODEL_CONFIGURED",
                        "no model requested or configured for stage " + stage));
        LlmModel model = models.find(name)
                .orElseThrow(() -> new ModelConfigurationException("MODEL_NOT_FOUND",
                        "model '" + name + "' (stage " + stage + ") does not exist"));
        Set<Capability> missing = EnumSet.noneOf(Capability.class);
        missing.addAll(stage.requiredCapabilities());
        missing.removeAll(model.capabilities());
        if (!missing.isEmpty()) {
            throw new ModelConfigurationException("MISSING_CAPABILITY",
                    "model '" + name + "' lacks " + missing + " needed by stage " + stage);
        }
        LlmEndpoint endpoint = endpoints.find(model.endpointName())
                .orElseThrow(() -> new ModelConfigurationException("ENDPOINT_NOT_FOUND",
                        "endpoint '" + model.endpointName() + "' of model '" + name + "' does not exist"));
        if (endpoint.sendsKeyInCleartext() && !allowKeysOverPlainHttp) {
            throw new ModelConfigurationException("API_KEY_OVER_HTTP", "endpoint '" + endpoint.name()
                    + "' would send its API key unencrypted; switch it to https");
        }
        return new ResolvedModel(model, endpoint);
    }

    private Optional<String> defaultFor(LlmStage stage) {
        Optional<String> direct = defaults.find(stage);
        if (direct.isPresent()) {
            return direct;
        }
        return stage.fallback().flatMap(defaults::find);
    }
}
