package pl.descgen.core.llm;

import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Server kinds. All speak the OpenAI chat-completions protocol; the type only sets defaults. */
public enum LlmProvider {
    OPENAI("https://api.openai.com/v1", true),
    LITELLM("http://localhost:4000/v1", false),
    LM_STUDIO("http://localhost:1234/v1", false),
    LLAMA_CPP("http://localhost:8080/v1", false),
    OPENAI_COMPATIBLE(null, false);

    private final @Nullable String defaultBaseUrl;
    private final boolean apiKeyRequired;

    LlmProvider(@Nullable String defaultBaseUrl, boolean apiKeyRequired) {
        this.defaultBaseUrl = defaultBaseUrl;
        this.apiKeyRequired = apiKeyRequired;
    }

    public Optional<String> defaultBaseUrl() {
        return Optional.ofNullable(defaultBaseUrl);
    }

    public boolean apiKeyRequired() {
        return apiKeyRequired;
    }
}
