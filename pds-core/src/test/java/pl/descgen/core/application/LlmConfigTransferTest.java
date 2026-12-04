package pl.descgen.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmConfiguration;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmImportReport;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.testing.CoreWorld;

class LlmConfigTransferTest {

    private static LlmConfiguration.Endpoint endpoint(String name, LlmProvider provider, String url,
            @org.jspecify.annotations.Nullable ApiKey key, boolean hadKey, Map<String, String> headers,
            List<String> headerNames) {
        return new LlmConfiguration.Endpoint(name, provider, URI.create(url), key, hadKey, headers, headerNames,
                Duration.ofSeconds(90), 3);
    }

    private static LlmModel model(String name, String endpoint, Set<Capability> capabilities) {
        return new LlmModel(name, endpoint, name + "-remote", ModelParameters.DEFAULT, capabilities, 7);
    }

    @Test
    void exportLeavesSecretsOutAndSaysWhichExist() {
        CoreWorld world = new CoreWorld().configured();
        world.llmAdmin.saveEndpoint(endpoint("openai", LlmProvider.OPENAI, "https://api.openai.com/v1",
                new ApiKey("sk-secret"), false, Map.of("OpenAI-Project", "proj"), List.of()).toEndpoint());

        world.llmAdmin.exportTo(new ByteArrayOutputStream());

        LlmConfiguration written = Objects.requireNonNull(world.llmConfigFiles.written);
        LlmConfiguration.Endpoint openai = written.endpoints().stream().filter(e -> "openai".equals(e.name()))
                .findFirst().orElseThrow();
        assertThat(openai.apiKey()).isNull();
        assertThat(openai.hasApiKey()).isTrue();
        assertThat(openai.extraHeaders()).isEmpty();
        assertThat(openai.extraHeaderNames()).containsExactly("OpenAI-Project");
        assertThat(written.models()).extracting(LlmModel::name).contains("vision", "writer", "polisher");
        assertThat(written.stageDefaults()).containsEntry(LlmStage.EXTRACTION, "vision");
    }

    @Test
    void importsIntoAnEmptyServiceAndListsTheSecretsToEnter() {
        CoreWorld world = new CoreWorld();
        world.llmConfigFiles.toRead = new LlmConfiguration(
                List.of(endpoint("openai", LlmProvider.OPENAI, "https://api.openai.com/v1", new ApiKey("sk-1"), true,
                                Map.of(), List.of("OpenAI-Project")),
                        endpoint("lan", LlmProvider.LM_STUDIO, "http://localhost:1234/v1", null, true, Map.of(),
                                List.of())),
                List.of(model("gpt", "openai", Set.of(Capability.VISION, Capability.JSON_SCHEMA)),
                        model("local", "lan", Set.of())),
                Map.of(LlmStage.EXTRACTION, "gpt", LlmStage.VISION, "gpt", LlmStage.POLISH, "local"));

        LlmImportReport report = world.llmAdmin.importFrom(new ByteArrayInputStream(new byte[0]));

        assertThat(report.endpointsCreated()).containsExactly("openai", "lan");
        assertThat(report.modelsCreated()).containsExactly("gpt", "local");
        assertThat(report.defaultsSet()).containsEntry(LlmStage.VISION, "gpt").hasSize(3);
        assertThat(report.kept()).isEmpty();
        assertThat(report.secretsToEnter()).containsExactly("openai: header OpenAI-Project", "lan: API key");
        assertThat(world.llmAdmin.endpoint("openai").apiKey()).isEqualTo(new ApiKey("sk-1"));
        assertThat(world.llmAdmin.endpoint("openai").timeout()).isEqualTo(Duration.ofSeconds(90));
        assertThat(world.llmAdmin.model("gpt").version()).isEqualTo(1);
        assertThat(world.llmAdmin.stageDefaults()).containsEntry(LlmStage.POLISH, "local");
    }

    @Test
    void neverReplacesWhatIsAlreadyHere() {
        CoreWorld world = new CoreWorld().configured();
        LlmConfiguration file = new LlmConfiguration(
                List.of(endpoint("lmstudio", LlmProvider.LITELLM, "http://localhost:4000/v1", null, false, Map.of(),
                        List.of())),
                List.of(model("vision", "lmstudio", Set.of()), model("extra", "lmstudio", Set.of())),
                Map.of(LlmStage.EXTRACTION, "extra", LlmStage.DESCRIPTION, "writer", LlmStage.CATEGORY, "extra"));

        LlmImportReport report = world.llmAdmin.importConfiguration(file);

        assertThat(report.endpointsCreated()).isEmpty();
        assertThat(report.modelsCreated()).containsExactly("extra");
        assertThat(report.defaultsSet()).containsExactly(Map.entry(LlmStage.CATEGORY, "extra"));
        assertThat(report.kept()).containsExactly("endpoint lmstudio", "model vision", "default EXTRACTION (vision)");
        assertThat(world.llmAdmin.endpoint("lmstudio").provider()).isEqualTo(LlmProvider.LM_STUDIO);
        assertThat(world.llmAdmin.model("vision").remoteModelId()).isEqualTo("qwen2.5-vl-7b-instruct");
        assertThat(world.llmAdmin.stageDefaults()).containsEntry(LlmStage.EXTRACTION, "vision");

        LlmImportReport again = world.llmAdmin.importConfiguration(file);
        assertThat(again.modelsCreated()).isEmpty();
        assertThat(again.defaultsSet()).isEmpty();
    }

    @Test
    void refusesTheWholeFileBeforeWritingAnything() {
        CoreWorld world = new CoreWorld();
        LlmConfiguration.Endpoint openaiWithoutKey = endpoint("openai", LlmProvider.OPENAI,
                "https://api.openai.com/v1", null, true, Map.of(), List.of());
        LlmConfiguration.Endpoint lan = endpoint("lan", LlmProvider.LM_STUDIO, "http://localhost:1234/v1", null,
                false, Map.of(), List.of());

        assertRefused(world, new LlmConfiguration(List.of(lan, openaiWithoutKey), List.of(), Map.of()),
                "API_KEY_REQUIRED", "add \"apiKey\"");
        assertRefused(world, new LlmConfiguration(List.of(lan), List.of(model("m", "elsewhere", Set.of())),
                Map.of()), "UNKNOWN_ENDPOINT", "neither here nor in the file");
        assertRefused(world, new LlmConfiguration(List.of(lan), List.of(model("m", "lan", Set.of())),
                Map.of(LlmStage.VISION, "m")), "MISSING_CAPABILITY", "VISION");
        assertRefused(world, new LlmConfiguration(List.of(lan), List.of(), Map.of(LlmStage.POLISH, "ghost")),
                "UNKNOWN_MODEL", "ghost");
        assertRefused(world, new LlmConfiguration(List.of(lan, lan), List.of(), Map.of()), "INVALID_INPUT",
                "appears twice");
        assertRefused(world, new LlmConfiguration(List.of(lan),
                List.of(model("m", "lan", Set.of()), model("m", "lan", Set.of())), Map.of()), "INVALID_INPUT",
                "appears twice");
        assertRefused(world, new LlmConfiguration(List.of(endpoint("remote", LlmProvider.OPENAI_COMPATIBLE,
                        "http://10.0.0.5:8000/v1", new ApiKey("sk"), true, Map.of(), List.of())), List.of(), Map.of()),
                "API_KEY_OVER_HTTP", "unencrypted");

        assertThat(world.llmAdmin.endpoints()).isEmpty();
        assertThat(world.llmAdmin.models()).isEmpty();
        assertThat(world.llmAdmin.stageDefaults()).isEmpty();
    }

    @Test
    void checksEveryEntryEvenOneThatWouldBeKept() {
        CoreWorld world = new CoreWorld().configured();
        LlmConfiguration.Endpoint fresh = endpoint("fresh", LlmProvider.LM_STUDIO, "http://localhost:1234/v1", null,
                false, Map.of(), List.of());

        // "vision" is kept here, but the file's entry points at an endpoint nobody has
        assertRefused(world, new LlmConfiguration(List.of(fresh), List.of(model("vision", "ghost", Set.of())),
                Map.of()), "UNKNOWN_ENDPOINT", "ghost");
        // EXTRACTION keeps its default here, but the file names a model nobody has
        assertRefused(world, new LlmConfiguration(List.of(fresh), List.of(), Map.of(LlmStage.EXTRACTION, "ghost")),
                "UNKNOWN_MODEL", "ghost");
        world.defaults.set(LlmStage.VISION, "vision");
        assertRefused(world, new LlmConfiguration(List.of(fresh), List.of(), Map.of(LlmStage.VISION, "writer")),
                "MISSING_CAPABILITY", "VISION");

        assertThat(world.llmAdmin.endpoints()).extracting(LlmEndpoint::name).containsExactly("lmstudio");
    }

    @Test
    void keepsRowsWrittenByOthersWhileImporting() {
        CoreWorld world = new CoreWorld();
        LlmConfiguration.Endpoint lan = endpoint("lan", LlmProvider.LM_STUDIO, "http://localhost:1234/v1", null,
                true, Map.of(), List.of());
        LlmEndpoint theirs = endpoint("lan", LlmProvider.LITELLM, "http://localhost:4000/v1", null, false, Map.of(),
                List.of()).toEndpoint();
        LlmModel theirModel = model("m", "lan", Set.of());
        world.endpoints.beforeInsert = () -> {
            // someone else saves the same names between the import's checks and its writes
            world.endpoints.byName.put("lan", theirs);
            world.models.byName.put("m", theirModel);
            world.defaults.set(LlmStage.POLISH, "m");
        };

        LlmImportReport report = world.llmAdmin.importConfiguration(new LlmConfiguration(List.of(lan),
                List.of(model("m", "lan", Set.of(Capability.JSON_MODE))), Map.of(LlmStage.POLISH, "m")));

        assertThat(report.endpointsCreated()).isEmpty();
        assertThat(report.modelsCreated()).isEmpty();
        assertThat(report.defaultsSet()).isEmpty();
        assertThat(report.secretsToEnter()).isEmpty();
        assertThat(report.kept()).containsExactly("endpoint lan", "model m", "default POLISH (m)");
        assertThat(world.llmAdmin.endpoint("lan")).isEqualTo(theirs);
        assertThat(world.llmAdmin.model("m")).isEqualTo(theirModel);
    }

    @Test
    void setsNoDefaultOnAModelSomeoneElseSavedWithoutTheStagesCapabilities() {
        CoreWorld world = new CoreWorld();
        LlmModel theirs = model("m", "lan", Set.of());
        world.endpoints.beforeInsert = () -> world.models.byName.put("m", theirs);

        LlmImportReport report = world.llmAdmin.importConfiguration(new LlmConfiguration(
                List.of(endpoint("lan", LlmProvider.LM_STUDIO, "http://localhost:1234/v1", null, false, Map.of(),
                        List.of())),
                List.of(model("m", "lan", Set.of(Capability.VISION))),
                Map.of(LlmStage.VISION, "m", LlmStage.POLISH, "m")));

        assertThat(report.endpointsCreated()).containsExactly("lan");
        assertThat(report.modelsCreated()).isEmpty();
        assertThat(report.defaultsSet()).containsExactly(Map.entry(LlmStage.POLISH, "m"));
        assertThat(report.kept()).containsExactly("model m", "default VISION (not set: model m here lacks [VISION])");
        assertThat(world.llmAdmin.stageDefaults()).doesNotContainKey(LlmStage.VISION);
    }

    private static void assertRefused(CoreWorld world, LlmConfiguration file, String code, String message) {
        assertThatThrownBy(() -> world.llmAdmin.importConfiguration(file))
                .isInstanceOfSatisfying(InvalidInputException.class, e -> {
                    assertThat(e.code()).isEqualTo(code);
                    assertThat(e.getMessage()).contains(message);
                });
    }
}
