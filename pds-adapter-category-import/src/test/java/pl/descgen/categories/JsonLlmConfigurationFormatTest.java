package pl.descgen.categories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmConfiguration;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelParameters;

class JsonLlmConfigurationFormatTest {

    private final JsonLlmConfigurationFormat format = new JsonLlmConfigurationFormat();

    private static InputStream in(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void writesNoSecretsAndReadsBackTheSameConfiguration() {
        LlmEndpoint openai = new LlmEndpoint("openai", LlmProvider.OPENAI, URI.create("https://api.openai.com/v1"),
                new ApiKey("sk-very-secret"), Map.of("OpenAI-Project", "proj_secret"), Duration.ofMinutes(2), 2, 4);
        LlmModel gpt = new LlmModel("gpt", "openai", "gpt-6.2-sol", new ModelParameters(null, null, 1),
                Set.of(Capability.VISION, Capability.JSON_SCHEMA), 3);
        LlmModel deepseek = new LlmModel("deepseek", "openai", "deepseek-flash", new ModelParameters(0.7, 4096, 2),
                Set.of(), 1);
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        format.write(LlmConfiguration.exported(List.of(openai), List.of(gpt, deepseek),
                Map.of(LlmStage.EXTRACTION, "gpt")), out);

        String json = out.toString(StandardCharsets.UTF_8);
        assertThat(json).contains("\"format\" : \"pds-llm-config\"").contains("\"hasApiKey\" : true")
                .contains("\"OpenAI-Project\"").doesNotContain("sk-very-secret").doesNotContain("proj_secret")
                .doesNotContain("\"version\"");
        LlmConfiguration read = format.read(in(json));
        LlmConfiguration.Endpoint endpoint = read.endpoints().getFirst();
        assertThat(endpoint.name()).isEqualTo("openai");
        assertThat(endpoint.apiKey()).isNull();
        assertThat(endpoint.missingSecrets()).containsExactly("API key", "header OpenAI-Project");
        assertThat(endpoint.timeout()).isEqualTo(Duration.ofMinutes(2));
        assertThat(endpoint.maxConcurrency()).isEqualTo(2);
        assertThat(read.models()).extracting(LlmModel::name).containsExactly("gpt", "deepseek");
        assertThat(read.models().get(0).capabilities()).containsExactlyInAnyOrder(Capability.VISION,
                Capability.JSON_SCHEMA);
        assertThat(read.models().get(0).parameters().temperature()).isNull();
        assertThat(read.models().get(1).parameters()).isEqualTo(new ModelParameters(0.7, 4096, 2));
        assertThat(read.stageDefaults()).containsExactly(Map.entry(LlmStage.EXTRACTION, "gpt"));
    }

    @Test
    void readsSecretsAddedByHandDefaultsAndFilesWithoutAFormatField() {
        LlmConfiguration read = format.read(in("""
                {"endpoints": [{"name": "openai", "provider": "openai", "apiKey": "sk-1",
                                "extraHeaders": {"OpenAI-Project": "p"}, "extraHeaderNames": ["OpenAI-Project"]},
                               {"name": "ds", "provider": "OPENAI_COMPATIBLE", "baseUrl": "https://api.deepseek.com"}],
                 "models": [{"name": "m", "endpoint": "ds", "remoteModelId": "deepseek-flash"}],
                 "stageDefaults": {"POLISH": "m", "VISION": null}}
                """));

        LlmConfiguration.Endpoint openai = read.endpoints().getFirst();
        assertThat(openai.apiKey()).isEqualTo(new ApiKey("sk-1"));
        assertThat(openai.hasApiKey()).isTrue();
        assertThat(openai.baseUrl()).isEqualTo(URI.create("https://api.openai.com/v1"));
        assertThat(openai.timeout()).isEqualTo(Duration.ofMinutes(2));
        assertThat(openai.missingSecrets()).isEmpty();
        assertThat(openai.toEndpoint().extraHeaders()).containsEntry("OpenAI-Project", "p");
        assertThat(read.endpoints().get(1).maxConcurrency()).isEqualTo(1);
        assertThat(read.models().getFirst().parameters().maxRetries()).isEqualTo(1);
        assertThat(read.stageDefaults()).containsExactly(Map.entry(LlmStage.POLISH, "m"));
        assertThat(format.read(in("{}")).endpoints()).isEmpty();
    }

    @Test
    void treatsNullsAndBlanksAsLeftOut() {
        LlmConfiguration read = format.read(in("""
                {"format": "pds-llm-config", "endpoints": [{"name": "lan", "provider": "LM_STUDIO", "baseUrl": " ",
                    "apiKey": "", "hasApiKey": "yes", "extraHeaders": null, "extraHeaderNames": null,
                    "timeoutSeconds": null, "maxConcurrency": null}],
                 "models": [{"name": "m", "endpoint": "lan", "remoteModelId": "r", "temperature": null,
                    "maxOutputTokens": null, "maxRetries": null, "capabilities": null}],
                 "stageDefaults": null}
                """));

        LlmConfiguration.Endpoint lan = read.endpoints().getFirst();
        assertThat(lan.baseUrl()).isEqualTo(URI.create("http://localhost:1234/v1"));
        assertThat(lan.apiKey()).isNull();
        assertThat(lan.hasApiKey()).isFalse();
        assertThat(lan.missingSecrets()).isEmpty();
        assertThat(read.models().getFirst().parameters()).isEqualTo(new ModelParameters(null, null, 1));
        assertThat(read.models().getFirst().capabilities()).isEmpty();
        assertThat(read.stageDefaults()).isEmpty();
        LlmConfiguration empty = format.read(in("{\"endpoints\": null, \"models\": null}"));
        assertThat(empty.endpoints()).isEmpty();
        assertThat(empty.models()).isEmpty();
    }

    @Test
    void reportsAnUnreadableStream() throws IOException {
        try (InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("disk gone");
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                throw new IOException("disk gone");
            }
        }) {
            assertThatThrownBy(() -> format.read(broken)).isInstanceOfSatisfying(InvalidInputException.class,
                    e -> assertThat(e.getMessage()).contains("disk gone"));
        }
    }

    @Test
    void refusesMalformedFiles() {
        for (String json : List.of("not json", "[]", "{\"format\": \"pds-prompts\"}", "{\"endpoints\": {}}",
                "{\"endpoints\": [1]}", "{\"endpoints\": [{\"provider\": \"OPENAI\"}]}",
                "{\"endpoints\": [{\"name\": \"x\", \"provider\": \"NOPE\"}]}",
                "{\"endpoints\": [{\"name\": \"x\", \"provider\": \"OPENAI_COMPATIBLE\"}]}",
                "{\"endpoints\": [{\"name\": \"x\", \"provider\": \"LM_STUDIO\", \"timeoutSeconds\": 1.5}]}",
                "{\"endpoints\": [{\"name\": \"x\", \"provider\": \"LM_STUDIO\", \"apiKey\": 5}]}",
                "{\"endpoints\": [{\"name\": \"x\", \"provider\": \"LM_STUDIO\", \"baseUrl\": \"http://a b\"}]}",
                "{\"endpoints\": [{\"name\": \"x\", \"provider\": \"LM_STUDIO\", \"extraHeaders\": []}]}",
                "{\"endpoints\": [{\"name\": \"x\", \"provider\": \"LM_STUDIO\", \"extraHeaders\": {\"A\": 1}}]}",
                "{\"endpoints\": [{\"name\": \"x\", \"provider\": \"LM_STUDIO\", \"extraHeaderNames\": \"A\"}]}",
                "{\"models\": [{\"name\": \"m\", \"endpoint\": \"e\", \"remoteModelId\": \"r\","
                        + " \"temperature\": \"hot\"}]}",
                "{\"models\": [{\"name\": \"m\", \"endpoint\": \"e\", \"remoteModelId\": \"r\","
                        + " \"capabilities\": [1]}]}",
                "{\"models\": [{\"name\": \"m\", \"endpoint\": \"e\"}]}",
                "{\"stageDefaults\": []}", "{\"stageDefaults\": {\"POLISH\": 3}}",
                "{\"stageDefaults\": {\"NOPE\": \"m\"}}",
                "{\"formatVersion\": 2}", "{\"formatVersion\": \"1\"}", "{\"formatVersion\": 1.5}",
                "{\"endpoints\": [{\"name\": \"x\", \"provider\": \"LM_STUDIO\", \"maxConcurrency\": 9999999999}]}",
                "{\"models\": [{\"name\": \"m\", \"endpoint\": \"e\", \"remoteModelId\": \"r\","
                        + " \"maxOutputTokens\": \"many\"}]}")) {
            assertThatThrownBy(() -> format.read(in(json))).as(json)
                    .isInstanceOfSatisfying(InvalidInputException.class,
                            e -> assertThat(e.code()).isEqualTo("LLM_CONFIG_FILE_INVALID"));
        }
    }

    @Test
    void refusesAnOversizedFile() {
        byte[] big = new byte[5 * 1024 * 1024 + 2];
        assertThatThrownBy(() -> format.read(new ByteArrayInputStream(big)))
                .isInstanceOfSatisfying(InvalidInputException.class, e -> assertThat(e.getMessage()).contains("MB"));
    }
}
