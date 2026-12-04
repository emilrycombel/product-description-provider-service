package pl.descgen.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.product.SourceBundle;
import pl.descgen.core.product.SourceImage;
import pl.descgen.core.template.TemplateMode;

/** Request bodies and their conversion into domain types. Validation lives in the domain. */
final class Dtos {

    private Dtos() {
    }

    static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field) {
        try {
            return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("INVALID_INPUT", field + " must be one of " + EnumSet.allOf(type), e);
        }
    }

    static ModelSelection models(@Nullable Map<String, String> models) {
        if (models == null || models.isEmpty()) {
            return ModelSelection.NONE;
        }
        Map<LlmStage, String> out = new EnumMap<>(LlmStage.class);
        models.forEach((stage, model) -> out.put(parseEnum(LlmStage.class, stage, "models key"), model));
        return new ModelSelection(out);
    }

    /**
     * An image of a supplier source.
     *
     * @param url        image URL
     * @param base64     inline bytes
     * @param mediaType  media type of inline bytes
     * @param galleryUrl Allegro gallery URL if already uploaded
     */
    @Schema(description = "One image: either a URL to fetch or inline base64 bytes.")
    record ImageDto(
            @Schema(
                    description = "Image URL (http or https; private and loopback addresses are refused).",
                    example = "https://cdn.supplier-a.example/p/123/1.jpg")
            @Nullable String url,
            @Schema(description = "Inline image bytes, base64. Use instead of url.") @Nullable String base64,
            @Schema(description = "Media type of the inline bytes.", example = "image/jpeg") @Nullable String mediaType,
            @Schema(
                    description = "Allegro gallery URL, if the image is already uploaded there.",
                    example = "https://a.allegroimg.com/original/11/abc.jpg")
            @Nullable String galleryUrl) {

        SourceImage toDomain() {
            return new SourceImage(url == null ? null : URI.create(url), base64, mediaType, galleryUrl);
        }
    }

    /**
     * One supplier's data.
     *
     * @param supplierId   supplier
     * @param language     language hint
     * @param titles       titles
     * @param descriptions descriptions
     * @param images       images
     */
    @Schema(description = "One supplier's data for the product, in any language.")
    record SourceDto(
            @Schema(
                    description = "Supplier id; used for supplier priorities and provenance.",
                    example = "hurtownia-a",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String supplierId,
            @Schema(
                    description = "Language hint (BCP 47); detected when omitted.",
                    example = "de")
            @Nullable String language,
            @Schema(description = "Product titles.") @Nullable List<String> titles,
            @Schema(description = "Product descriptions, plain text or HTML.") @Nullable List<String> descriptions,
            @Schema(
                    description = "Product images; duplicates across suppliers are merged.")
            @Nullable List<ImageDto> images) {

        SourceBundle toDomain() {
            return new SourceBundle(supplierId, language, titles == null ? List.of() : titles,
                    descriptions == null ? List.of() : descriptions,
                    images == null ? List.of() : images.stream().map(ImageDto::toDomain).toList());
        }
    }

    /**
     * Extraction request.
     *
     * @param sources    supplier sources
     * @param categoryId optional caller-chosen category
     * @param models     optional model per stage
     */
    @Schema(description = "Build structured data from one or more supplier sources.")
    record ExtractionRequest(
            @Schema(
                    description = "Supplier sources; at least one.",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            List<SourceDto> sources,
            @Schema(
                    description = "Allegro category to use instead of automatic assignment.",
                    example = "257936")
            @Nullable String categoryId,
            @Schema(
                    description = "Model name per stage (EXTRACTION, VISION, CATEGORY), overriding the defaults.",
                    example = "{\"VISION\": \"qwen-vl\"}")
            @Nullable Map<String, String> models) {

        JobRequest.Extraction toDomain() {
            List<SourceBundle> bundles = new ArrayList<>();
            sources.forEach(s -> bundles.add(s.toDomain()));
            return new JobRequest.Extraction(bundles, categoryId == null ? null : CategoryId.of(categoryId),
                    Dtos.models(models));
        }
    }

    /**
     * Description request; every field optional.
     *
     * @param structuredDataVersion version to describe, default latest
     * @param language              default pl-PL
     * @param models                model per stage
     * @param polish                default true
     * @param templateMode          AUTO, FORCE_NEW or NONE; default AUTO
     */
    @Schema(description = "Generate a description; every field is optional.")
    record DescriptionRequest(
            @Schema(
                    description = "Structured-data version to describe; default the latest.",
                    example = "3")
            @Nullable Integer structuredDataVersion,
            @Schema(
                    description = "Output language; only pl-PL is supported.",
                    example = "pl-PL")
            @Nullable String language,
            @Schema(
                    description = "Model name per stage (DESCRIPTION, POLISH).",
                    example = "{\"DESCRIPTION\": \"writer\"}")
            @Nullable Map<String, String> models,
            @Schema(
                    description = "Run the Polish proof-reading pass; default true.",
                    example = "true")
            @Nullable Boolean polish,
            @Schema(
                    description = "AUTO reuses a collection template when one fits, FORCE_NEW writes a new one, NONE "
                            + "never uses one.",
                    example = "AUTO",
                    allowableValues = {"AUTO", "FORCE_NEW", "NONE"})
            @Nullable String templateMode) {

        JobRequest.GenerateDescription toDomain(@Nullable String modelShorthand) {
            ModelSelection selection = Dtos.models(models);
            if (modelShorthand != null && selection.requestedFor(LlmStage.DESCRIPTION).isEmpty()) {
                Map<LlmStage, String> merged = new EnumMap<>(LlmStage.class);
                merged.putAll(selection.requested());
                merged.put(LlmStage.DESCRIPTION, modelShorthand);
                selection = new ModelSelection(merged);
            }
            return new JobRequest.GenerateDescription(structuredDataVersion,
                    language == null ? JobRequest.GenerateDescription.DEFAULT_LANGUAGE : language, selection,
                    polish == null || polish,
                    templateMode == null ? TemplateMode.AUTO : parseEnum(TemplateMode.class, templateMode,
                            "templateMode"));
        }
    }

    /**
     * Set a category.
     *
     * @param categoryId Allegro leaf category id
     */
    @Schema(description = "Set the product's Allegro category.")
    record CategoryRequest(
            @Schema(
                    description = "Allegro leaf category id.",
                    example = "257936",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String categoryId) {
    }

    /**
     * Gallery URL of an image.
     *
     * @param url https URL in the offer gallery
     */
    @Schema(description = "Gallery URL of an image, needed for the Allegro rendering.")
    record GalleryUrlRequest(
            @Schema(
                    description = "https URL of the image in the offer gallery.",
                    example = "https://a.allegroimg.com/original/11/abc.jpg",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String url) {
    }

    /**
     * Endpoint create or update.
     *
     * @param provider       server kind
     * @param baseUrl        base URL; default per provider
     * @param apiKey         write-only; omit to keep the stored key
     * @param extraHeaders   extra headers
     * @param timeoutSeconds per call, default 120
     * @param maxConcurrency parallel calls, default 1
     */
    @Schema(description = "Create or update a named LLM endpoint.")
    record EndpointRequest(
            @Schema(
                    description = "Server kind; decides the default base URL.",
                    example = "LM_STUDIO",
                    requiredMode = Schema.RequiredMode.REQUIRED,
                    allowableValues = {"OPENAI", "LITELLM", "LM_STUDIO", "LLAMA_CPP", "OPENAI_COMPATIBLE"})
            String provider,
            @Schema(
                    description = "OpenAI-compatible base URL ending in /v1; default per provider.",
                    example = "http://10.0.0.5:1234/v1")
            @Nullable String baseUrl,
            @Schema(
                    description = "API key; write-only and stored encrypted. Omit on update to keep the stored key. "
                            + "Refused for plain-http endpoints on other hosts unless "
                            + "pds.llm.allow-api-keys-over-http is set.")
            @Nullable String apiKey,
            @Schema(
                    description = "Extra HTTP headers sent with every call.")
            @Nullable Map<String, String> extraHeaders,
            @Schema(
                    description = "Timeout per call in seconds; default 120.",
                    example = "120")
            @Nullable Integer timeoutSeconds,
            @Schema(
                    description = "Parallel calls allowed on this endpoint; default 1.",
                    example = "1")
            @Nullable Integer maxConcurrency) {

        static final int DEFAULT_TIMEOUT_SECONDS = 120;

        LlmEndpoint toDomain(String name) {
            return toDomain(name, null);
        }

        /** The stored key fills in an omitted one before validation, so updates may leave keys out. */
        LlmEndpoint toDomain(String name, @Nullable ApiKey storedKey) {
            LlmProvider type = parseEnum(LlmProvider.class, provider, "provider");
            String url = baseUrl != null ? baseUrl : type.defaultBaseUrl()
                    .orElseThrow(() -> new InvalidInputException("baseUrl is required for " + type));
            return new LlmEndpoint(name, type, URI.create(url),
                    apiKey == null || apiKey.isBlank() ? storedKey : new ApiKey(apiKey),
                    extraHeaders == null ? Map.of() : extraHeaders,
                    Duration.ofSeconds(timeoutSeconds == null ? DEFAULT_TIMEOUT_SECONDS : timeoutSeconds),
                    maxConcurrency == null ? 1 : maxConcurrency, 0);
        }
    }

    /**
     * Model create or update.
     *
     * @param endpoint        endpoint name
     * @param remoteModelId   id on the server
     * @param temperature     optional
     * @param maxOutputTokens optional
     * @param maxRetries      default 1
     * @param capabilities    VISION, JSON_SCHEMA, JSON_MODE
     */
    @Schema(description = "Create or update a named model on an endpoint.")
    record ModelRequest(
            @Schema(
                    description = "Name of the endpoint serving the model.",
                    example = "lmstudio",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String endpoint,
            @Schema(
                    description = "Model id on that server, as listed by GET /llm-endpoints/{name}/remote-models.",
                    example = "qwen2.5-vl-7b-instruct",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String remoteModelId,
            @Schema(description = "Sampling temperature, 0.0 to 2.0.", example = "0.2") @Nullable Double temperature,
            @Schema(
                    description = "Output token limit, 64 to 200000.",
                    example = "4096")
            @Nullable Integer maxOutputTokens,
            @Schema(
                    description = "Retries of a failed call, 0 to 5; default 1.",
                    example = "1")
            @Nullable Integer maxRetries,
            @Schema(
                    description = "What the model supports; VISION is needed for image reading.",
                    example = "[\"VISION\", \"JSON_SCHEMA\"]")
            @Nullable List<String> capabilities) {

        LlmModel toDomain(String name) {
            Set<Capability> caps = EnumSet.noneOf(Capability.class);
            if (capabilities != null) {
                capabilities.forEach(c -> caps.add(parseEnum(Capability.class, c, "capabilities")));
            }
            return new LlmModel(name, endpoint, remoteModelId,
                    new ModelParameters(temperature, maxOutputTokens, maxRetries == null ? 1 : maxRetries), caps, 0);
        }
    }

    /**
     * A new category.
     *
     * @param id       category id, the Allegro id for real categories
     * @param parentId parent, absent for a root
     * @param name     display name
     * @param leaf     whether offers can use it; true when absent
     */
    @Schema(description = "A category to add. A leaf parent stops being a leaf.")
    record CategoryCreateRequest(
            @Schema(description = "Category id; use the Allegro id.", example = "330001",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String id,
            @Schema(description = "Parent category id; absent for a root.", example = "10532")
            @Nullable String parentId,
            @Schema(description = "Display name; must not contain '>'.", example = "Szkła na aparat",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String name,
            @Schema(description = "Whether offers can use it. Default true.", example = "true")
            @Nullable Boolean leaf) {
    }

    /**
     * Changes to a category; absent fields keep their value.
     *
     * @param name new name; paths below it change too
     * @param leaf new leaf flag; a category with active subcategories cannot be a leaf
     */
    @Schema(description = "Changes to a category; absent fields keep their value.")
    record CategoryUpdateRequest(
            @Schema(description = "New name; paths below it change too.", example = "Folie i szkła ochronne")
            @Nullable String name,
            @Schema(description = "Whether offers can use it.", example = "true")
            @Nullable Boolean leaf) {
    }

    /**
     * Stage default.
     *
     * @param model model name
     */
    @Schema(description = "Default model of a stage.")
    record StageDefaultRequest(
            @Schema(
                    description = "Model name.",
                    example = "qwen-vl",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String model) {
    }

    /**
     * New prompt.
     *
     * @param name      unique name
     * @param stage     stage
     * @param isDefault make it the stage default
     * @param body      first version text
     */
    @Schema(description = "A new prompt with its first version.")
    record PromptCreateRequest(
            @Schema(
                    description = "Unique prompt name.",
                    example = "etui-telefony",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String name,
            @Schema(
                    description = "Stage the prompt is for.",
                    example = "DESCRIPTION",
                    requiredMode = Schema.RequiredMode.REQUIRED,
                    allowableValues = {"EXTRACTION", "VISION", "CATEGORY", "DESCRIPTION", "POLISH"})
            String stage,
            @Schema(
                    description = "Make it the default prompt of its stage.",
                    example = "false")
            @Nullable Boolean isDefault,
            @Schema(
                    description = "Prompt text. The output contract is appended by the service, so it need not "
                            + "describe JSON.",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String body) {
    }

    /**
     * New prompt version.
     *
     * @param body text
     */
    @Schema(description = "A new version of a prompt.")
    record PromptVersionRequest(
            @Schema(description = "Prompt text.", requiredMode = Schema.RequiredMode.REQUIRED) String body) {
    }

    /**
     * Category prompt assignment.
     *
     * @param prompt prompt name
     */
    @Schema(description = "Assign a prompt to a category; subcategories inherit it.")
    record AssignPromptRequest(
            @Schema(
                    description = "Prompt name.",
                    example = "etui-telefony",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String prompt) {
    }

    /**
     * Variant keys.
     *
     * @param keys fact keys
     */
    @Schema(description = "Fact keys that may differ between products sharing a collection template.")
    record VariantKeysRequest(
            @Schema(
                    description = "Fact keys.",
                    requiredMode = Schema.RequiredMode.REQUIRED,
                    example = "[\"color\", \"compatibleModels\", \"ean\", \"sku\"]")
            List<String> keys) {
    }

    /**
     * HAL link.
     *
     * @param href target
     * @param name optional name
     * @param type optional media type
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Link(String href, @Nullable String name, @Nullable String type) {

        static Link to(String href) {
            return new Link(href, null, null);
        }
    }
}
