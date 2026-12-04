package pl.descgen.categories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.prompt.PromptBundle;

class JsonPromptFileFormatTest {

    private final JsonPromptFileFormat format = new JsonPromptFileFormat();

    private static InputStream in(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void writesAFileThatReadsBackTheSamePrompts() {
        List<PromptBundle> prompts = List.of(
                new PromptBundle("glass", LlmStage.DESCRIPTION, true, List.of(
                        new PromptBundle.Version(1, "Pisz krótko.\nBez emoji.", Instant.parse("2026-12-01T10:00:00Z")),
                        new PromptBundle.Version(2, "Pisz \"krótko\" — ąęł.", null)),
                        List.of(CategoryId.of("10532"))),
                new PromptBundle("vision", LlmStage.VISION, false,
                        List.of(new PromptBundle.Version(1, "Opisz zdjęcie.", null)), List.of()));
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        format.write(prompts, out);

        String json = out.toString(StandardCharsets.UTF_8);
        assertThat(json).contains("\"format\" : \"pds-prompts\"").contains("\"formatVersion\" : 1");
        assertThat(format.read(new ByteArrayInputStream(out.toByteArray()))).isEqualTo(prompts);
    }

    @Test
    void readsMinimalFilesWithOnlyNamesStagesAndBodies() {
        List<PromptBundle> read = format.read(in("""
                {"prompts": [{"name": "p", "stage": "description", "categories": ["10532", "353"],
                  "versions": [{"body": "a"}, {"body": "b", "createdAt": null}]}]}"""));

        assertThat(read).singleElement().satisfies(p -> {
            assertThat(p.stage()).isEqualTo(LlmStage.DESCRIPTION);
            assertThat(p.isDefault()).isFalse();
            assertThat(p.versions()).extracting(PromptBundle.Version::version).containsExactly(1, 2);
            assertThat(p.categories()).containsExactly(CategoryId.of("10532"), CategoryId.of("353"));
        });
    }

    @Test
    void refusesMalformedFilesWithTheReason() {
        assertThatThrownBy(() -> format.read(in("not json"))).isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("not valid JSON");
        assertThatThrownBy(() -> format.read(in("[]"))).hasMessageContaining("\"prompts\" array");
        assertThatThrownBy(() -> format.read(in("{\"format\": \"other\", \"prompts\": []}")))
                .hasMessageContaining("not a prompt file");
        for (String version : List.of("2", "\"1\"", "1.5")) {
            assertThatThrownBy(() -> format.read(in("{\"formatVersion\": " + version + ", \"prompts\": []}")))
                    .as(version).hasMessageContaining("unsupported formatVersion");
        }
        assertThat(format.read(in("{\"format\": \"pds-prompts\", \"formatVersion\": 1, \"prompts\": []}"))).isEmpty();
        assertThatThrownBy(() -> format.read(in("{\"prompts\": [1]}"))).hasMessageContaining("prompt 1 is not");
        assertThatThrownBy(() -> format.read(in("{\"prompts\": [{\"stage\": \"POLISH\", \"versions\": []}]}")))
                .hasMessageContaining("needs a text \"name\"");
        assertThatThrownBy(() -> format.read(in("""
                {"prompts": [{"name": "p", "stage": "NOPE", "versions": [{"body": "a"}]}]}""")))
                .hasMessageContaining("unknown stage 'NOPE'");
        assertThatThrownBy(() -> format.read(in("""
                {"prompts": [{"name": "p", "stage": "POLISH", "default": "yes", "versions": [{"body": "a"}]}]}""")))
                .hasMessageContaining("default must be true or false");
        assertThatThrownBy(() -> format.read(in("{\"prompts\": [{\"name\": \"p\", \"stage\": \"POLISH\"}]}")))
                .hasMessageContaining("non-empty \"versions\"");
        assertThatThrownBy(() -> format.read(in("""
                {"prompts": [{"name": "p", "stage": "POLISH", "versions": ["a"]}]}""")))
                .hasMessageContaining("version 1 is not an object");
        assertThatThrownBy(() -> format.read(in("""
                {"prompts": [{"name": "p", "stage": "POLISH", "versions": [{"body": "a", "createdAt": "x"}]}]}""")))
                .hasMessageContaining("createdAt is not an ISO instant");
        assertThatThrownBy(() -> format.read(in("""
                {"prompts": [{"name": "p", "stage": "POLISH", "categories": "3", "versions": [{"body": "a"}]}]}""")))
                .hasMessageContaining("categories must be an array");
        for (String bad : List.of("10532", "null", "{}")) {
            assertThatThrownBy(() -> format.read(in("{\"prompts\": [{\"name\": \"p\", \"stage\": \"DESCRIPTION\","
                    + " \"categories\": [" + bad + "], \"versions\": [{\"body\": \"a\"}]}]}")))
                    .as(bad).hasMessageContaining("category ids must be text");
        }
    }

    @Test
    void refusesFilesTooLargeOrUnreadable() throws IOException {
        byte[] spaces = new byte[20 * 1024 * 1024 + 2];
        java.util.Arrays.fill(spaces, (byte) ' ');
        assertThatThrownBy(() -> format.read(new ByteArrayInputStream(spaces)))
                .hasMessageContaining("larger than 20 MB");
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
            assertThatThrownBy(() -> format.read(broken)).hasMessageContaining("disk gone");
        }
    }
}
