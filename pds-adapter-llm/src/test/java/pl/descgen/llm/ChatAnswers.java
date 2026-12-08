package pl.descgen.llm;

import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;

import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Stubs an OpenAI-compatible chat completion on the test's WireMock server. */
final class ChatAnswers {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ChatAnswers() {
    }

    /** Every chat completion answers with this assistant message. */
    static void answer(String content) {
        String body = JSON.writeValueAsString(Map.of("id", "c", "object", "chat.completion", "created", 1,
                "model", "m", "choices", List.of(Map.of("index", 0, "finish_reason", "stop",
                        "message", Map.of("role", "assistant", "content", content))),
                "usage", Map.of("prompt_tokens", 1, "completion_tokens", 1, "total_tokens", 2)));
        stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(okJson(body)));
    }
}
