package pl.descgen.categories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.descgen.core.category.CategoryRecord;

class CategoryImportAdapterTest {

    private final JsonCategoryDumpReader reader = new JsonCategoryDumpReader();

    private static InputStream in(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void readsAllegroShapedArraysWrappersAndLines() {
        String array = "[{\"id\":\"1\",\"name\":\"Elektronika\",\"parent\":null,\"leaf\":false},"
                + "{\"id\":\"2\",\"name\":\"Szkła\",\"parent\":{\"id\":\"1\"},\"leaf\":true}]";
        String wrapped = "{\"categories\":" + array + "}";
        String lines = "{\"id\":\"1\",\"name\":\"Elektronika\"}\n\n{\"id\":\"2\",\"name\":\"Szkła\",\"parentId\":\"1\","
                + "\"leaf\":true}\n";
        List<CategoryRecord> expected = List.of(new CategoryRecord("1", null, "Elektronika", false),
                new CategoryRecord("2", "1", "Szkła", true));

        assertThat(reader.read(in(array))).isEqualTo(expected);
        assertThat(reader.read(in(wrapped))).isEqualTo(expected);
        assertThat(reader.read(in(lines))).isEqualTo(expected);
        assertThat(reader.read(in("  "))).isEmpty();
    }

    @Test
    void rejectsBrokenEntries() {
        assertThatThrownBy(() -> reader.read(in("[{\"id\":\"1\"}]"))).hasMessageContaining("needs id and name");
        assertThatThrownBy(() -> reader.read(in("{\"id\":\"1\",\"name\":\"a\"}\nnot json")))
                .hasMessageContaining("line 2");
    }

    @Test
    void stagesReadsAndDeletesFiles(@TempDir Path dir) throws IOException {
        LocalFileStaging staging = new LocalFileStaging(dir.resolve("uploads"));

        String ref = staging.stage(in("hello"), 10);
        try (InputStream content = staging.open(ref)) {
            assertThat(new String(content.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("hello");
        }
        staging.delete(ref);

        assertThatThrownBy(() -> staging.open(ref)).hasMessageContaining("gone");
        assertThatThrownBy(() -> staging.open("../../etc/passwd")).hasMessageContaining("invalid");
        assertThatThrownBy(() -> staging.stage(in("x".repeat(11)), 10)).hasMessageContaining("exceeds");
        try (var files = Files.list(dir.resolve("uploads"))) {
            assertThat(files).isEmpty();
        }
    }
}
