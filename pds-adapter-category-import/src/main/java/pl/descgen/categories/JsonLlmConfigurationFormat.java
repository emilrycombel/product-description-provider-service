package pl.descgen.categories;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmConfiguration;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.port.out.LlmConfigurationFormat;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The models configuration as a JSON file:
 * <pre>
 * {"format": "pds-llm-config", "formatVersion": 1,
 *  "endpoints": [{"name": "openai", "provider": "OPENAI", "baseUrl": "https://api.openai.com/v1",
 *                 "hasApiKey": true, "extraHeaderNames": ["OpenAI-Project"], "timeoutSeconds": 120,
 *                 "maxConcurrency": 1}],
 *  "models": [{"name": "gpt", "endpoint": "openai", "remoteModelId": "gpt-6.2-sol", "temperature": null,
 *              "maxOutputTokens": null, "maxRetries": 1, "capabilities": ["JSON_SCHEMA", "VISION"]}],
 *  "stageDefaults": {"EXTRACTION": "gpt"}}
 * </pre>
 * Exports never contain secrets. For reading, an endpoint may also carry {@code "apiKey"} and
 * {@code "extraHeaders"} (header name to value), added by hand. The format fields are optional, so the
 * first exports, written without them, read too.
 */
public final class JsonLlmConfigurationFormat implements LlmConfigurationFormat {

    static final String FORMAT = "pds-llm-config";
    static final int FORMAT_VERSION = 1;
    private static final String CODE = "LLM_CONFIG_FILE_INVALID";
    private static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final int DEFAULT_TIMEOUT_SECONDS = 120;

    private final JsonMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT)
            .disable(StreamWriteFeature.AUTO_CLOSE_TARGET).build();

    @Override
    public void write(LlmConfiguration configuration, OutputStream out) {
        ObjectNode root = mapper.createObjectNode();
        root.put("format", FORMAT);
        root.put("formatVersion", FORMAT_VERSION);
        ArrayNode endpoints = root.putArray("endpoints");
        for (LlmConfiguration.Endpoint e : configuration.endpoints()) {
            ObjectNode node = endpoints.addObject();
            node.put("name", e.name());
            node.put("provider", e.provider().name());
            node.put("baseUrl", e.baseUrl().toString());
            node.put("hasApiKey", e.hasApiKey());
            ArrayNode headers = node.putArray("extraHeaderNames");
            e.extraHeaderNames().forEach(headers::add);
            node.put("timeoutSeconds", e.timeout().toSeconds());
            node.put("maxConcurrency", e.maxConcurrency());
        }
        ArrayNode models = root.putArray("models");
        for (LlmModel m : configuration.models()) {
            ObjectNode node = models.addObject();
            node.put("name", m.name());
            node.put("endpoint", m.endpointName());
            node.put("remoteModelId", m.remoteModelId());
            node.put("temperature", m.parameters().temperature());
            node.put("maxOutputTokens", m.parameters().maxOutputTokens());
            node.put("maxRetries", m.parameters().maxRetries());
            ArrayNode capabilities = node.putArray("capabilities");
            m.capabilities().stream().map(Enum::name).sorted().forEach(capabilities::add);
        }
        ObjectNode defaults = root.putObject("stageDefaults");
        configuration.stageDefaults().forEach((stage, model) -> defaults.put(stage.name(), model));
        mapper.writeValue(out, root);
    }

    @Override
    public LlmConfiguration read(InputStream in) {
        JsonNode root;
        try {
            byte[] bytes = in.readNBytes((int) MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw new InvalidInputException(CODE, "the configuration file is larger than "
                        + MAX_BYTES / 1024 / 1024 + " MB");
            }
            root = mapper.readTree(bytes);
        } catch (IOException | JacksonException e) {
            throw new InvalidInputException(CODE, "the configuration file is not valid JSON: " + e.getMessage(), e);
        }
        if (root == null || !root.isObject()) {
            throw new InvalidInputException(CODE, "expected an object with \"endpoints\", \"models\" and "
                    + "\"stageDefaults\"");
        }
        JsonNode format = root.get("format");
        if (format != null && !FORMAT.equals(format.asString())) {
            throw new InvalidInputException(CODE, "this is not a models configuration file (format " + format + ")");
        }
        JsonNode version = root.get("formatVersion");
        // files written before the format fields existed have none; any other version is not ours to guess at
        if (version != null && !(version.isIntegralNumber() && version.canConvertToInt()
                && version.intValue() == FORMAT_VERSION)) {
            throw new InvalidInputException(CODE, "unsupported formatVersion " + version + "; this service reads "
                    + "version " + FORMAT_VERSION);
        }
        List<LlmConfiguration.Endpoint> endpoints = new ArrayList<>();
        for (JsonNode node : array(root, "endpoints")) {
            endpoints.add(endpoint(node, "endpoint " + (endpoints.size() + 1)));
        }
        List<LlmModel> models = new ArrayList<>();
        for (JsonNode node : array(root, "models")) {
            models.add(model(node, "model " + (models.size() + 1)));
        }
        return new LlmConfiguration(endpoints, models, stageDefaults(root.get("stageDefaults")));
    }

    private static List<JsonNode> array(JsonNode root, String field) {
        JsonNode value = root.get(field);
        List<JsonNode> out = new ArrayList<>();
        if (value == null || value.isNull()) {
            return out;
        }
        if (!value.isArray()) {
            throw new InvalidInputException(CODE, "\"" + field + "\" must be an array");
        }
        for (JsonNode node : value) {
            if (!node.isObject()) {
                throw new InvalidInputException(CODE, "every entry of \"" + field + "\" must be an object");
            }
            out.add(node);
        }
        return out;
    }

    private static LlmConfiguration.Endpoint endpoint(JsonNode node, String position) {
        String name = text(node, "name", position);
        String where = position + " (" + name + ")";
        LlmProvider provider = enumValue(LlmProvider.class, text(node, "provider", where), where);
        String url = optionalText(node, "baseUrl", where);
        if (url == null) {
            url = provider.defaultBaseUrl().orElseThrow(() -> new InvalidInputException(CODE,
                    where + " needs a \"baseUrl\" for " + provider));
        }
        String key = optionalText(node, "apiKey", where);
        JsonNode hasKey = node.get("hasApiKey");
        return new LlmConfiguration.Endpoint(name, provider, uri(url, where), key == null ? null : new ApiKey(key),
                hasKey != null && hasKey.isBoolean() && hasKey.booleanValue(), headers(node.get("extraHeaders"), where),
                texts(node.get("extraHeaderNames"), "extraHeaderNames", where),
                Duration.ofSeconds(number(node, "timeoutSeconds", DEFAULT_TIMEOUT_SECONDS, where)),
                number(node, "maxConcurrency", 1, where));
    }

    private static LlmModel model(JsonNode node, String position) {
        String name = text(node, "name", position);
        String where = position + " (" + name + ")";
        JsonNode temperature = node.get("temperature");
        if (temperature != null && !temperature.isNull() && !temperature.isNumber()) {
            throw new InvalidInputException(CODE, where + ": temperature must be a number");
        }
        JsonNode maxTokens = node.get("maxOutputTokens");
        Integer tokens = maxTokens == null || maxTokens.isNull() ? null
                : number(node, "maxOutputTokens", 0, where);
        Set<Capability> capabilities = EnumSet.noneOf(Capability.class);
        texts(node.get("capabilities"), "capabilities", where)
                .forEach(c -> capabilities.add(enumValue(Capability.class, c, where)));
        ModelParameters parameters = new ModelParameters(
                temperature == null || temperature.isNull() ? null : temperature.doubleValue(), tokens,
                number(node, "maxRetries", 1, where));
        return new LlmModel(name, text(node, "endpoint", where), text(node, "remoteModelId", where), parameters,
                capabilities, 0);
    }

    private static Map<LlmStage, String> stageDefaults(@Nullable JsonNode node) {
        Map<LlmStage, String> out = new EnumMap<>(LlmStage.class);
        if (node == null || node.isNull()) {
            return out;
        }
        if (!node.isObject()) {
            throw new InvalidInputException(CODE, "\"stageDefaults\" must map stage names to model names");
        }
        for (Map.Entry<String, JsonNode> e : node.properties()) {
            if (!e.getValue().isNull()) {
                if (!e.getValue().isString()) {
                    throw new InvalidInputException(CODE, "the default for " + e.getKey() + " must be a model name");
                }
                out.put(enumValue(LlmStage.class, e.getKey(), "stageDefaults"), e.getValue().asString());
            }
        }
        return out;
    }

    private static Map<String, String> headers(@Nullable JsonNode node, String where) {
        Map<String, String> out = new LinkedHashMap<>();
        if (node == null || node.isNull()) {
            return out;
        }
        if (!node.isObject()) {
            throw new InvalidInputException(CODE, where + ": extraHeaders must map header names to values");
        }
        for (Map.Entry<String, JsonNode> e : node.properties()) {
            if (!e.getValue().isString()) {
                throw new InvalidInputException(CODE, where + ": header " + e.getKey() + " needs a text value");
            }
            out.put(e.getKey(), e.getValue().asString());
        }
        return out;
    }

    private static List<String> texts(@Nullable JsonNode node, String field, String where) {
        List<String> out = new ArrayList<>();
        if (node == null || node.isNull()) {
            return out;
        }
        if (!node.isArray()) {
            throw new InvalidInputException(CODE, where + ": " + field + " must be an array of text");
        }
        for (JsonNode value : node) {
            if (!value.isString()) {
                throw new InvalidInputException(CODE, where + ": " + field + " must be an array of text");
            }
            out.add(value.asString());
        }
        return out;
    }

    private static String text(JsonNode node, String field, String where) {
        String value = optionalText(node, field, where);
        if (value == null) {
            throw new InvalidInputException(CODE, where + " needs a text \"" + field + "\"");
        }
        return value;
    }

    private static @Nullable String optionalText(JsonNode node, String field, String where) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw new InvalidInputException(CODE, where + ": \"" + field + "\" must be text");
        }
        return value.asString().isBlank() ? null : value.asString();
    }

    private static int number(JsonNode node, String field, int fallback, String where) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return fallback;
        }
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new InvalidInputException(CODE, where + ": " + field + " must be a whole number");
        }
        return value.intValue();
    }

    private static URI uri(String value, String where) {
        try {
            return new URI(value);
        } catch (URISyntaxException e) {
            throw new InvalidInputException(CODE, where + ": baseUrl is not a URL", e);
        }
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value, String where) {
        try {
            return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException(CODE, where + ": unknown " + type.getSimpleName() + " '" + value + "'", e);
        }
    }
}
