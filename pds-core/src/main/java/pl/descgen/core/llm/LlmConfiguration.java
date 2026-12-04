package pl.descgen.core.llm;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.Names;

/**
 * Endpoints, models and stage defaults as they travel in a file. API keys and header values are
 * secrets: an export leaves them out and only says that they exist, and an import uses them when a
 * file carries them.
 *
 * @param endpoints     the endpoints
 * @param models        the models; their versions are ignored
 * @param stageDefaults model name per stage
 */
public record LlmConfiguration(List<Endpoint> endpoints, List<LlmModel> models, Map<LlmStage, String> stageDefaults) {

    public LlmConfiguration {
        endpoints = List.copyOf(endpoints);
        models = List.copyOf(models);
        Map<LlmStage, String> copy = new EnumMap<>(LlmStage.class);
        copy.putAll(stageDefaults);
        stageDefaults = Collections.unmodifiableMap(copy);
    }

    /** The configuration as exported: no API keys and no header values. */
    public static LlmConfiguration exported(List<LlmEndpoint> endpoints, List<LlmModel> models,
            Map<LlmStage, String> stageDefaults) {
        return new LlmConfiguration(endpoints.stream().map(Endpoint::exported).toList(), models, stageDefaults);
    }

    /**
     * One endpoint in a file.
     *
     * @param name             unique name
     * @param provider         server kind
     * @param baseUrl          base URL
     * @param apiKey           the key, when the file carries one
     * @param hasApiKey        whether the endpoint had a key where it was exported
     * @param extraHeaders     header values the file carries
     * @param extraHeaderNames every header the endpoint sends, with or without a value in the file
     * @param timeout          per-call timeout
     * @param maxConcurrency   parallel calls
     */
    public record Endpoint(
            String name,
            LlmProvider provider,
            URI baseUrl,
            @Nullable ApiKey apiKey,
            boolean hasApiKey,
            Map<String, String> extraHeaders,
            List<String> extraHeaderNames,
            Duration timeout,
            int maxConcurrency) {

        public Endpoint {
            Names.requireValid("endpoint", name);
            Objects.requireNonNull(provider, "provider");
            Objects.requireNonNull(baseUrl, "baseUrl");
            Objects.requireNonNull(timeout, "timeout");
            hasApiKey = hasApiKey || apiKey != null;
            extraHeaders = Map.copyOf(new TreeMap<>(extraHeaders));
            SortedSet<String> names = new TreeSet<>(extraHeaderNames);
            names.addAll(extraHeaders.keySet());
            extraHeaderNames = List.copyOf(names);
        }

        static Endpoint exported(LlmEndpoint e) {
            return new Endpoint(e.name(), e.provider(), e.baseUrl(), null, e.apiKey() != null, Map.of(),
                    List.copyOf(e.extraHeaders().keySet()), e.timeout(), e.maxConcurrency());
        }

        /** The endpoint to store, with the secrets the file carries; validated like any saved endpoint. */
        public LlmEndpoint toEndpoint() {
            return new LlmEndpoint(name, provider, baseUrl, apiKey, extraHeaders, timeout, maxConcurrency, 1);
        }

        /** Secrets the endpoint had where it was exported but this file does not carry. */
        public List<String> missingSecrets() {
            List<String> out = new ArrayList<>();
            if (hasApiKey && apiKey == null) {
                out.add("API key");
            }
            extraHeaderNames.stream().filter(h -> !extraHeaders.containsKey(h)).forEach(h -> out.add("header " + h));
            return out;
        }
    }
}
