package pl.descgen.llm;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.ResolvedModel;

/**
 * Builds and caches one LangChain4j client per model version, and one concurrency permit pool per
 * endpoint version (shared by all its models). Editing a model or endpoint changes its cache key,
 * so stale clients are simply never asked for again.
 */
final class ChatModels {

    /** Local servers ignore the key, but the OpenAI client wants one. */
    static final String NO_KEY = "not-needed";

    private final Map<String, ChatModel> clients = new ConcurrentHashMap<>();
    private final Map<String, Semaphore> permitsByEndpoint = new ConcurrentHashMap<>();

    ChatModel client(ResolvedModel resolved) {
        return clients.computeIfAbsent(resolved.cacheKey(), k -> build(resolved));
    }

    Semaphore permits(LlmEndpoint endpoint) {
        return permitsByEndpoint.computeIfAbsent(endpoint.name() + "@" + endpoint.version(),
                k -> new Semaphore(endpoint.maxConcurrency(), true));
    }

    private static ChatModel build(ResolvedModel resolved) {
        LlmEndpoint endpoint = resolved.endpoint();
        ApiKey key = endpoint.apiKey();
        var builder = OpenAiChatModel.builder()
                .baseUrl(endpoint.baseUrl().toString())
                .apiKey(key == null ? NO_KEY : key.value())
                .modelName(resolved.model().remoteModelId())
                .timeout(endpoint.timeout())
                .maxRetries(resolved.model().parameters().maxRetries())
                .customHeaders(endpoint.extraHeaders())
                .strictJsonSchema(false);
        if (resolved.model().capabilities().contains(Capability.JSON_SCHEMA)) {
            builder.supportedCapabilities(Set.of(dev.langchain4j.model.chat.Capability.RESPONSE_FORMAT_JSON_SCHEMA));
        }
        return builder.build();
    }
}
