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
import pl.descgen.core.common.InvalidInputException;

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
    void readsTheRetiredFlagOfExportedTrees() {
        String exported = "[{\"id\":\"1\",\"name\":\"Elektronika\",\"parent\":null,\"leaf\":false,"
                + "\"retired\":false},"
                + "{\"id\":\"2\",\"name\":\"Stare\",\"parent\":{\"id\":\"1\"},\"leaf\":true,\"retired\":true},"
                + "{\"id\":\"3\",\"name\":\"Nowe\",\"parent\":{\"id\":\"1\"},\"leaf\":true,\"retired\":null}]";

        assertThat(reader.read(in(exported))).containsExactly(new CategoryRecord("1", null, "Elektronika", false),
                new CategoryRecord("2", "1", "Stare", true, true), new CategoryRecord("3", "1", "Nowe", true));
        assertThatThrownBy(() -> reader.read(in("[{\"id\":\"1\",\"name\":\"a\",\"retired\":\"yes\"}]")))
                .hasMessageContaining("retired must be true or false");
        assertThatThrownBy(() -> reader.read(in("[{\"id\":\"1\",\"name\":\"a\",\"leaf\":1}]")))
                .hasMessageContaining("leaf must be true or false");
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

    @Test
    void rejectsOtherShapesAndBlankFields() {
        assertThatThrownBy(() -> reader.read(in("{\"items\": []}"))).hasMessageContaining("needs id and name");
        assertThatThrownBy(() -> reader.read(in("{\"id\":\"1\",\"name\":\"a\"}\n[3]")))
                .hasMessageContaining("line 2 is not a JSON object");
        assertThatThrownBy(() -> reader.read(in("[{\"id\":\"1\",\"name\":\" \"}]")))
                .hasMessageContaining("needs id and name");
        assertThat(reader.read(in("[{\"id\":\"2\",\"name\":\"a\",\"parent\":{\"name\":\"x\"},"
                + "\"parentId\":null}]"))).containsExactly(new CategoryRecord("2", null, "a", false));
    }

    @Test
    void stagingReportsIoFailuresAndCleansUp(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("not-a-directory"), "x");
        LocalFileStaging staging = new LocalFileStaging(dir.resolve("uploads"));
        assertThatThrownBy(() -> new LocalFileStaging(file.resolve("sub")))
                .isInstanceOf(java.io.UncheckedIOException.class).hasMessageContaining("staging directory");
        try (InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("disk on fire");
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                throw new IOException("disk on fire");
            }
        }) {
            assertThatThrownBy(() -> staging.stage(failing, 10))
                    .isInstanceOf(java.io.UncheckedIOException.class).hasMessageContaining("cannot stage upload");
        }
        try (var files = Files.list(dir.resolve("uploads"))) {
            assertThat(files).isEmpty();
        }
    }

    @Test
    void rejectsStructuredValuesAndOtherWrapperShapes() {
        assertThatThrownBy(() -> reader.read(in("{\"categories\":{\"entry\":{\"id\":\"1\",\"name\":\"a\"}}}")))
                .hasMessageContaining("must be an array");
        assertThatThrownBy(() -> reader.read(in("[{\"id\":{\"v\":1},\"name\":\"a\"}]")))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("plain values");
        assertThatThrownBy(() -> reader.read(in("[{\"id\":\"2\",\"name\":\"a\",\"parent\":{\"id\":[1]}}]")))
                .hasMessageContaining("plain values");
        assertThatThrownBy(() -> reader.read(in("[{\"id\":\"2\",\"name\":\"a\",\"leaf\":{}}]")))
                .hasMessageContaining("leaf must be true or false");
        assertThat(reader.read(in("[{\"id\":2,\"name\":\"a\",\"leaf\":null}]")))
                .containsExactly(new CategoryRecord("2", null, "a", false));
    }

    @Test
    void unreadableDumpsAreInvalidDumps() throws IOException {
        try (InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("reset");
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                throw new IOException("reset");
            }
        }) {
            assertThatThrownBy(() -> reader.read(broken)).isInstanceOfSatisfying(InvalidInputException.class,
                    e -> assertThat(e.code()).isEqualTo("CATEGORY_DUMP_INVALID"));
        }
    }
}
