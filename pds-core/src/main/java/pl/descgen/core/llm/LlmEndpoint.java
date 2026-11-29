package pl.descgen.core.llm;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.Names;

/**
 * One model server, e.g. an LM Studio box or a LiteLLM proxy. Many {@link LlmModel}s point at it.
 *
 * @param name           unique name used by models
 * @param provider       server kind
 * @param baseUrl        OpenAI-compatible base URL, ending before {@code /chat/completions}
 * @param apiKey         optional secret
 * @param extraHeaders   additional HTTP headers sent with every call
 * @param timeout        per-call timeout
 * @param maxConcurrency parallel calls allowed across all models of this endpoint
 * @param version        optimistic version, bumped on every change
 */
public record LlmEndpoint(
        String name,
        LlmProvider provider,
        URI baseUrl,
        @Nullable ApiKey apiKey,
        Map<String, String> extraHeaders,
        Duration timeout,
        int maxConcurrency,
        int version) {

    public LlmEndpoint {
        Names.requireValid("endpoint", name);
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(baseUrl, "baseUrl");
        String scheme = baseUrl.getScheme();
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new InvalidInputException("baseUrl must be an http or https URL");
        }
        String host = baseUrl.getHost();
        if (host == null || host.isBlank()) {
            throw new InvalidInputException("baseUrl must name a server, e.g. http://localhost:1234/v1");
        }
        if (provider.apiKeyRequired() && apiKey == null) {
            throw new InvalidInputException("provider " + provider + " requires an API key");
        }
        extraHeaders = Map.copyOf(new TreeMap<>(extraHeaders));
        if (timeout.isNegative() || timeout.isZero()) {
            throw new InvalidInputException("timeout must be positive");
        }
        if (maxConcurrency < 1 || maxConcurrency > 64) {
            throw new InvalidInputException("maxConcurrency must be between 1 and 64");
        }
    }

    public LlmEndpoint withVersion(int newVersion) {
        return new LlmEndpoint(name, provider, baseUrl, apiKey, extraHeaders, timeout, maxConcurrency, newVersion);
    }

    /** True when an API key would travel unencrypted: plain http to a host other than this machine. */
    public boolean sendsKeyInCleartext() {
        return apiKey != null && "http".equals(baseUrl.getScheme()) && !isLoopback(baseUrl.getHost());
    }

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // the loopback addresses are the rule itself
    private static boolean isLoopback(@Nullable String host) {
        if (host == null) {
            return false;
        }
        String h = host.toLowerCase(Locale.ROOT);
        return "localhost".equals(h) || h.endsWith(".localhost") || h.startsWith("127.")
                || "[::1]".equals(h) || "::1".equals(h);
    }

    /** Keeps the stored key when an update omits it (keys are write-only). */
    public LlmEndpoint withApiKeyIfAbsent(@Nullable ApiKey existing) {
        if (apiKey != null || existing == null) {
            return this;
        }
        return new LlmEndpoint(name, provider, baseUrl, existing, extraHeaders, timeout, maxConcurrency, version);
    }
}
