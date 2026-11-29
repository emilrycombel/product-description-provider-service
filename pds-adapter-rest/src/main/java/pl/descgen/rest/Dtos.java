package pl.descgen.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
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
    record ImageDto(@Nullable String url, @Nullable String base64, @Nullable String mediaType,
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
    record SourceDto(String supplierId, @Nullable String language, @Nullable List<String> titles,
            @Nullable List<String> descriptions, @Nullable List<ImageDto> images) {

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
    record ExtractionRequest(List<SourceDto> sources, @Nullable String categoryId,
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
    record DescriptionRequest(@Nullable Integer structuredDataVersion, @Nullable String language,
            @Nullable Map<String, String> models, @Nullable Boolean polish, @Nullable String templateMode) {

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
    record CategoryRequest(String categoryId) {
    }

    /**
     * Gallery URL of an image.
     *
     * @param url https URL in the offer gallery
     */
    record GalleryUrlRequest(String url) {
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
    record EndpointRequest(String provider, @Nullable String baseUrl, @Nullable String apiKey,
            @Nullable Map<String, String> extraHeaders, @Nullable Integer timeoutSeconds,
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
    record ModelRequest(String endpoint, String remoteModelId, @Nullable Double temperature,
            @Nullable Integer maxOutputTokens, @Nullable Integer maxRetries, @Nullable List<String> capabilities) {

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
     * Stage default.
     *
     * @param model model name
     */
    record StageDefaultRequest(String model) {
    }

    /**
     * New prompt.
     *
     * @param name      unique name
     * @param stage     stage
     * @param isDefault make it the stage default
     * @param body      first version text
     */
    record PromptCreateRequest(String name, String stage, @Nullable Boolean isDefault, String body) {
    }

    /**
     * New prompt version.
     *
     * @param body text
     */
    record PromptVersionRequest(String body) {
    }

    /**
     * Category prompt assignment.
     *
     * @param prompt prompt name
     */
    record AssignPromptRequest(String prompt) {
    }

    /**
     * Variant keys.
     *
     * @param keys fact keys
     */
    record VariantKeysRequest(List<String> keys) {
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
