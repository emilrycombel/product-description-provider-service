package pl.descgen.categories;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryRecord;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.port.out.CategoryDumpReader;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads category dumps in the shape Allegro's {@code GET /sale/categories} returns per category
 * ({@code id}, {@code name}, {@code parent.id}, {@code leaf}). Accepts a JSON array, an object with
 * a {@code categories} array, or one object per line. {@code parentId} is accepted as well.
 */
public final class JsonCategoryDumpReader implements CategoryDumpReader {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Override
    public List<CategoryRecord> read(InputStream in) {
        String content;
        try {
            content = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            // the port has no checked exceptions: an unreadable dump is an invalid dump
            throw new InvalidInputException("CATEGORY_DUMP_INVALID", "cannot read the dump: " + e.getMessage(), e);
        }
        if (content.isEmpty()) {
            return List.of();
        }
        JsonNode whole = tryParse(content);
        if (whole != null && whole.isArray()) {
            return records(whole);
        }
        if (whole != null && whole.isObject() && whole.has("categories")) {
            JsonNode list = whole.get("categories");
            if (!list.isArray()) {
                throw new InvalidInputException("CATEGORY_DUMP_INVALID", "\"categories\" must be an array");
            }
            return records(list);
        }
        return lines(content);
    }

    private static List<CategoryRecord> records(JsonNode array) {
        List<CategoryRecord> out = new ArrayList<>();
        array.forEach(node -> out.add(record(node, out.size() + 1)));
        return out;
    }

    /** One JSON object per line (NDJSON); blank lines are skipped. */
    private List<CategoryRecord> lines(String content) {
        List<CategoryRecord> out = new ArrayList<>();
        List<String> lines = content.lines().toList();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            if (line.isEmpty()) {
                continue;
            }
            JsonNode node = tryParse(line);
            if (node == null || !node.isObject()) {
                throw new InvalidInputException("CATEGORY_DUMP_INVALID", "line " + (i + 1) + " is not a JSON object");
            }
            out.add(record(node, i + 1));
        }
        return out;
    }

    private @Nullable JsonNode tryParse(String text) {
        try {
            return mapper.readTree(text);
        } catch (JacksonException e) {
            return null;
        }
    }

    private static CategoryRecord record(JsonNode node, int position) {
        String id = text(node.get("id"));
        String name = text(node.get("name"));
        if (id == null || name == null) {
            throw new InvalidInputException("CATEGORY_DUMP_INVALID", "entry " + position + " needs id and name");
        }
        JsonNode parent = node.get("parent");
        String parentId = parent != null && parent.isObject() ? text(parent.get("id")) : text(node.get("parentId"));
        return new CategoryRecord(id, parentId, name, flag(node, "leaf", position), flag(node, "retired", position));
    }

    /** An optional boolean: absent or null is false, anything but true or false is refused. */
    private static boolean flag(JsonNode node, String field, int position) {
        JsonNode value = node.get(field);
        if (value != null && !value.isNull() && !value.isBoolean()) {
            throw new InvalidInputException("CATEGORY_DUMP_INVALID",
                    "entry " + position + ": " + field + " must be true or false");
        }
        return value != null && value.asBoolean();
    }

    private static @Nullable String text(@Nullable JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isValueNode()) {
            throw new InvalidInputException("CATEGORY_DUMP_INVALID", "ids and names must be plain values, not "
                    + node.getNodeType().name().toLowerCase(Locale.ROOT));
        }
        String value = node.asString().strip();
        return value.isEmpty() ? null : value;
    }
}
