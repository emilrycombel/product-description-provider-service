package pl.descgen.core.application;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.llm.LlmConfiguration;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmImportReport;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ProbeResult;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.port.in.LlmAdministration;
import pl.descgen.core.port.out.LlmConfigurationFormat;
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
    private final LlmConfigurationFormat format;
    private final boolean allowKeysOverPlainHttp;

    public LlmAdminService(LlmEndpointRepository endpoints, LlmModelRepository models,
            StageDefaultRepository defaults, LlmGateway llm, LlmConfigurationFormat format) {
        this(endpoints, models, defaults, llm, format, false);
    }

    /**
     * Admin service.
     *
     * @param format                 file format of the configuration export and import
     * @param allowKeysOverPlainHttp accept API keys for plain-http endpoints on other hosts, for a
     *                               trusted internal network only; off by default
     */
    public LlmAdminService(LlmEndpointRepository endpoints, LlmModelRepository models,
            StageDefaultRepository defaults, LlmGateway llm, LlmConfigurationFormat format,
            boolean allowKeysOverPlainHttp) {
        this.endpoints = endpoints;
        this.models = models;
        this.defaults = defaults;
        this.llm = llm;
        this.format = format;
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
        endpoints.save(keySafe(toSave));
        return toSave;
    }

    private LlmEndpoint keySafe(LlmEndpoint endpoint) {
        if (endpoint.sendsKeyInCleartext() && !allowKeysOverPlainHttp) {
            throw new InvalidInputException("API_KEY_OVER_HTTP", "endpoint '" + endpoint.name()
                    + "' would send its API key unencrypted to " + endpoint.baseUrl().getHost()
                    + "; use https, or set pds.llm.allow-api-keys-over-http on a trusted network");
        }
        return endpoint;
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

    // ---- configuration transfer ----

    @Override
    public LlmConfiguration exportConfiguration() {
        return LlmConfiguration.exported(endpoints.list(), models.list(), defaults.findAll());
    }

    @Override
    public void exportTo(OutputStream out) {
        format.write(exportConfiguration(), out);
    }

    @Override
    public LlmImportReport importFrom(InputStream in) {
        return importConfiguration(format.read(in));
    }

    @Override
    public LlmImportReport importConfiguration(LlmConfiguration file) {
        ImportPlan plan = new ImportPlan();
        planEndpoints(file, plan);
        planModels(file, plan);
        planDefaults(file, plan);
        return write(plan);
    }

    /**
     * Writes the plan. Each row is inserted only if it is still absent, in one atomic step, so a row
     * created by someone else since the plan was made is kept as it is and reported under kept. A
     * default is set only if the model stored under its name, which may be such a row, has the
     * capabilities the stage needs.
     */
    private LlmImportReport write(ImportPlan plan) {
        List<String> kept = new ArrayList<>(plan.kept());
        List<String> endpointsCreated = new ArrayList<>();
        List<String> secrets = new ArrayList<>();
        for (LlmEndpoint e : plan.endpoints()) {
            if (endpoints.insertIfAbsent(e)) {
                endpointsCreated.add(e.name());
                plan.secrets().getOrDefault(e.name(), List.of())
                        .forEach(secret -> secrets.add(e.name() + ": " + secret));
            } else {
                kept.add("endpoint " + e.name());
            }
        }
        List<String> modelsCreated = new ArrayList<>();
        for (LlmModel m : plan.models().values()) {
            if (models.insertIfAbsent(m)) {
                modelsCreated.add(m.name());
            } else {
                kept.add("model " + m.name());
            }
        }
        Map<LlmStage, String> defaultsSet = new EnumMap<>(LlmStage.class);
        plan.defaults().forEach((stage, name) -> {
            // checked again against the stored model: it may be someone else's, saved after the plan was made
            Optional<LlmModel> model = models.find(name);
            if (model.isEmpty() || !model.get().supports(stage.requiredCapabilities())) {
                kept.add("default " + stage + " (not set: model " + name + " here lacks "
                        + stage.requiredCapabilities() + ")");
            } else if (defaults.setIfAbsent(stage, name)) {
                defaultsSet.put(stage, name);
            } else {
                kept.add("default " + stage + " (" + defaults.find(stage).orElse("none") + ")");
            }
        });
        return new LlmImportReport(endpointsCreated, modelsCreated, defaultsSet, kept, secrets);
    }

    /** What an import will write, collected before anything is written. */
    private record ImportPlan(List<LlmEndpoint> endpoints, Map<String, LlmModel> models,
            Map<LlmStage, String> defaults, List<String> kept, Map<String, List<String>> secrets) {

        ImportPlan() {
            this(new ArrayList<>(), new LinkedHashMap<>(), new EnumMap<>(LlmStage.class), new ArrayList<>(),
                    new LinkedHashMap<>());
        }
    }

    private void planEndpoints(LlmConfiguration file, ImportPlan plan) {
        Set<String> seen = new HashSet<>();
        for (LlmConfiguration.Endpoint e : file.endpoints()) {
            if (!seen.add(e.name())) {
                throw new InvalidInputException("endpoint '" + e.name() + "' appears twice in the file");
            }
            if (endpoints.find(e.name()).isPresent()) {
                plan.kept().add("endpoint " + e.name());
                continue;
            }
            if (e.provider().apiKeyRequired() && e.apiKey() == null) {
                throw new InvalidInputException("API_KEY_REQUIRED", "endpoint '" + e.name() + "' (" + e.provider()
                        + ") needs an API key: exports leave keys out, so add \"apiKey\" to it in the file");
            }
            plan.endpoints().add(keySafe(e.toEndpoint()));
            plan.secrets().put(e.name(), e.missingSecrets());
        }
    }

    private void planModels(LlmConfiguration file, ImportPlan plan) {
        Set<String> seen = new HashSet<>();
        for (LlmModel m : file.models()) {
            if (!seen.add(m.name())) {
                throw new InvalidInputException("model '" + m.name() + "' appears twice in the file");
            }
            // checked for every model in the file, also one that is kept, so a broken file is refused whole
            boolean endpointKnown = endpoints.find(m.endpointName()).isPresent()
                    || plan.endpoints().stream().anyMatch(e -> e.name().equals(m.endpointName()));
            if (!endpointKnown) {
                throw new InvalidInputException("UNKNOWN_ENDPOINT", "model '" + m.name() + "' uses endpoint '"
                        + m.endpointName() + "', which is neither here nor in the file");
            }
            if (models.find(m.name()).isPresent()) {
                plan.kept().add("model " + m.name());
            } else {
                plan.models().put(m.name(), m.withVersion(1));
            }
        }
    }

    private void planDefaults(LlmConfiguration file, ImportPlan plan) {
        Map<LlmStage, String> current = defaults.findAll();
        file.stageDefaults().forEach((stage, name) -> {
            // checked for every default in the file, also one for a stage that keeps its default
            LlmModel model = Optional.ofNullable(plan.models().get(name)).or(() -> models.find(name))
                    .orElseThrow(() -> new InvalidInputException("UNKNOWN_MODEL", "the default for " + stage
                            + " is model '" + name + "', which is neither here nor in the file"));
            if (!model.supports(stage.requiredCapabilities())) {
                throw new InvalidInputException("MISSING_CAPABILITY", "model '" + name + "' lacks "
                        + stage.requiredCapabilities() + " needed by " + stage);
            }
            String here = current.get(stage);
            if (here == null) {
                plan.defaults().put(stage, name);
            } else if (!here.equals(name)) {
                plan.kept().add("default " + stage + " (" + here + ")");
            }
        });
    }
}
