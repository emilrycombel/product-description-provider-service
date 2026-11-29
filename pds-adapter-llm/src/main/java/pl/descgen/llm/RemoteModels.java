package pl.descgen.llm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.LlmEndpoint;
import tools.jackson.databind.JsonNode;

/** Lists models via the OpenAI-compatible {@code GET /models} that LM Studio, llama.cpp and LiteLLM all serve. */
final class RemoteModels {

    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    List<String> list(LlmEndpoint endpoint) {
        String base = endpoint.baseUrl().toString();
        URI uri = URI.create(base.endsWith("/") ? base + "models" : base + "/models");
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(endpoint.timeout()).GET();
        ApiKey key = endpoint.apiKey();
        if (key != null) {
            request.header("Authorization", "Bearer " + key.value());
        }
        endpoint.extraHeaders().forEach(request::header);
        HttpResponse<String> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new TransientFailureException("cannot reach " + uri + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransientFailureException("interrupted while listing models", e);
        }
        if (response.statusCode() != 200) {
            throw new InvalidInputException("REMOTE_MODELS_FAILED",
                    "GET " + uri + " answered HTTP " + response.statusCode());
        }
        JsonNode root = ModelOutput.parse(response.body());
        List<String> ids = new ArrayList<>();
        for (String field : List.of("data", "models")) {
            JsonNode array = root.get(field);
            if (array != null && array.isArray()) {
                array.forEach(m -> {
                    String id = m.isString() ? m.asString() : ModelOutput.text(m, "id");
                    if (id != null && !id.isBlank()) {
                        ids.add(id);
                    }
                });
            }
        }
        return ids.stream().distinct().sorted().toList();
    }
}
