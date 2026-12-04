package pl.descgen.categories;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.out.PromptFileFormat;
import pl.descgen.core.prompt.PromptBundle;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Prompts as a JSON file:
 * <pre>
 * {"format": "pds-prompts", "formatVersion": 1, "prompts": [
 *   {"name": "glass", "stage": "DESCRIPTION", "default": false, "categories": ["10532"],
 *    "versions": [{"version": 1, "createdAt": "2026-12-01T10:00:00Z", "body": "..."}]}]}
 * </pre>
 * Versions are oldest first. Reading needs only name, stage and the version bodies.
 */
public final class JsonPromptFileFormat implements PromptFileFormat {

    static final String FORMAT = "pds-prompts";
    static final int FORMAT_VERSION = 1;
    private static final String CODE = "PROMPT_FILE_INVALID";
    private static final long MAX_BYTES = 20L * 1024 * 1024;

    private final JsonMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT)
            .disable(StreamWriteFeature.AUTO_CLOSE_TARGET).build();

    @Override
    public void write(List<PromptBundle> prompts, OutputStream out) {
        ObjectNode root = mapper.createObjectNode();
        root.put("format", FORMAT);
        root.put("formatVersion", FORMAT_VERSION);
        ArrayNode list = root.putArray("prompts");
        for (PromptBundle p : prompts) {
            ObjectNode node = list.addObject();
            node.put("name", p.name());
            node.put("stage", p.stage().name());
            node.put("default", p.isDefault());
            ArrayNode categories = node.putArray("categories");
            p.categories().forEach(c -> categories.add(c.value()));
            ArrayNode versions = node.putArray("versions");
            for (PromptBundle.Version v : p.versions()) {
                ObjectNode version = versions.addObject();
                version.put("version", v.version());
                version.put("createdAt", v.createdAt() == null ? null : v.createdAt().toString());
                version.put("body", v.body());
            }
        }
        mapper.writeValue(out, root);
    }

    @Override
    public List<PromptBundle> read(InputStream in) {
        JsonNode root;
        try {
            byte[] bytes = in.readNBytes((int) MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw new InvalidInputException(CODE, "the prompt file is larger than " + MAX_BYTES / 1024 / 1024
                        + " MB");
            }
            root = mapper.readTree(bytes);
        } catch (IOException | JacksonException e) {
            throw new InvalidInputException(CODE, "the prompt file is not valid JSON: " + e.getMessage(), e);
        }
        if (root == null || !root.isObject() || !root.path("prompts").isArray()) {
            throw new InvalidInputException(CODE, "expected an object with a \"prompts\" array");
        }
        JsonNode format = root.get("format");
        if (format != null && !FORMAT.equals(format.asString())) {
            throw new InvalidInputException(CODE, "this is not a prompt file (format " + format + ")");
        }
        JsonNode version = root.get("formatVersion");
        // files written before the format fields existed have none; any other version is not ours to guess at
        if (version != null && !(version.isIntegralNumber() && version.canConvertToInt()
                && version.intValue() == FORMAT_VERSION)) {
            throw new InvalidInputException(CODE, "unsupported formatVersion " + version + "; this service reads "
                    + "version " + FORMAT_VERSION);
        }
        List<PromptBundle> out = new ArrayList<>();
        for (JsonNode node : root.get("prompts")) {
            out.add(prompt(node, out.size() + 1));
        }
        return out;
    }

    private static PromptBundle prompt(JsonNode node, int position) {
        String where = "prompt " + position;
        if (!node.isObject()) {
            throw new InvalidInputException(CODE, where + " is not an object");
        }
        String name = text(node, "name", where);
        LlmStage stage = stage(text(node, "stage", where + " (" + name + ")"), where);
        JsonNode isDefault = node.get("default");
        if (isDefault != null && !isDefault.isNull() && !isDefault.isBoolean()) {
            throw new InvalidInputException(CODE, where + ": default must be true or false");
        }
        List<PromptBundle.Version> list = versions(node.get("versions"), where + " (" + name + ")");
        List<CategoryId> categories = categories(node.get("categories"), where);
        return new PromptBundle(name, stage, isDefault != null && isDefault.asBoolean(), list, categories);
    }

    private static List<PromptBundle.Version> versions(@Nullable JsonNode versions, String where) {
        if (versions == null || !versions.isArray() || versions.isEmpty()) {
            throw new InvalidInputException(CODE, where + " needs a non-empty \"versions\" array");
        }
        List<PromptBundle.Version> list = new ArrayList<>();
        for (JsonNode v : versions) {
            String at = where + " version " + (list.size() + 1);
            if (!v.isObject()) {
                throw new InvalidInputException(CODE, at + " is not an object");
            }
            JsonNode number = v.get("version");
            list.add(new PromptBundle.Version(number != null && number.isInt() ? number.intValue() : list.size() + 1,
                    text(v, "body", at), instant(v.get("createdAt"), at)));
        }
        return list;
    }

    private static List<CategoryId> categories(@Nullable JsonNode assigned, String where) {
        List<CategoryId> categories = new ArrayList<>();
        if (assigned != null && !assigned.isNull()) {
            if (!assigned.isArray()) {
                throw new InvalidInputException(CODE, where + ": categories must be an array of ids");
            }
            for (JsonNode c : assigned) {
                // only text ids: a null or a number would turn into an id such as "null"
                if (!c.isString()) {
                    throw new InvalidInputException(CODE, where + ": category ids must be text, not " + c);
                }
                categories.add(CategoryId.of(c.asString()));
            }
        }
        return categories;
    }

    private static String text(JsonNode node, String field, String where) {
        JsonNode value = node.get(field);
        if (value == null || !value.isString() || value.asString().isBlank()) {
            throw new InvalidInputException(CODE, where + " needs a text \"" + field + "\"");
        }
        return value.asString();
    }

    private static LlmStage stage(String value, String where) {
        try {
            return LlmStage.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException(CODE, where + ": unknown stage '" + value + "'", e);
        }
    }

    private static @Nullable Instant instant(@Nullable JsonNode value, String where) {
        if (value == null || value.isNull()) {
            return null;
        }
        try {
            return Instant.parse(value.asString());
        } catch (DateTimeParseException e) {
            throw new InvalidInputException(CODE, where + ": createdAt is not an ISO instant", e);
        }
    }
}
