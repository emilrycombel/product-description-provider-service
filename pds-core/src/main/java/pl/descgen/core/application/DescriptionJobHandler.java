package pl.descgen.core.application;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.DomainException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.description.Description;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.description.DescriptionValidator;
import pl.descgen.core.description.GenerationInfo;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobType;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.port.out.DescriptionPromptInput;
import pl.descgen.core.port.out.DescriptionRepository;
import pl.descgen.core.port.out.GalleryUrlRepository;
import pl.descgen.core.port.out.IdGenerator;
import pl.descgen.core.port.out.LlmGateway;
import pl.descgen.core.port.out.StructuredDataRepository;
import pl.descgen.core.port.out.TemplateRepository;
import pl.descgen.core.product.GalleryUrls;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.prompt.EffectivePrompt;
import pl.descgen.core.template.CollectionTemplate;
import pl.descgen.core.template.Fingerprinter;
import pl.descgen.core.template.TemplateMode;
import pl.descgen.core.template.TemplateRenderer;
import pl.descgen.core.template.Templatizer;

/**
 * Generates a description: from a matching collection template when possible, otherwise with the
 * description model, a validation pass, one repair turn, an optional polish, and a new template.
 */
public final class DescriptionJobHandler implements JobHandler {

    static final String NO_CATEGORY_WARNING =
            "no category: default description prompt used and collection templates skipped";

    private final StructuredDataRepository structured;
    private final DescriptionRepository descriptions;
    private final TemplateRepository templates;
    private final GalleryUrlRepository galleries;
    private final LlmGateway llm;
    private final ModelResolver models;
    private final PromptResolver prompts;
    private final VariantKeyResolver variantKeys;
    private final DescriptionPolisher polisher;
    private final IdGenerator ids;
    private final Clock clock;
    private final DescriptionValidator validator = new DescriptionValidator();
    private final Fingerprinter fingerprinter = new Fingerprinter();
    private final Templatizer templatizer = new Templatizer();
    private final TemplateRenderer templateRenderer = new TemplateRenderer();

    public DescriptionJobHandler(StructuredDataRepository structured, DescriptionRepository descriptions,
            TemplateRepository templates, GalleryUrlRepository galleries, LlmGateway llm, ModelResolver models,
            PromptResolver prompts, VariantKeyResolver variantKeys, IdGenerator ids, Clock clock) {
        this.structured = structured;
        this.descriptions = descriptions;
        this.templates = templates;
        this.galleries = galleries;
        this.llm = llm;
        this.models = models;
        this.prompts = prompts;
        this.variantKeys = variantKeys;
        this.polisher = new DescriptionPolisher(llm);
        this.ids = ids;
        this.clock = clock;
    }

    @Override
    public JobType type() {
        return JobType.GENERATE_DESCRIPTION;
    }

    @Override
    public String handle(Job job) {
        if (!(job.request() instanceof JobRequest.GenerateDescription request)) {
            throw new IllegalArgumentException("not a description job: " + job.id());
        }
        ExternalId externalId = Objects.requireNonNull(job.externalId(), "externalId");
        StructuredData data = load(externalId, request.structuredDataVersion());
        // Without a category: the default prompt and variant keys, and no collection template
        // (the fingerprint needs a category), so a sibling is never matched across categories.
        CategoryId categoryId = data.categoryId();
        EffectivePrompt prompt = prompts.resolve(LlmStage.DESCRIPTION, categoryId);
        StructuredData latest = structured.findLatest(externalId).orElse(data);
        Map<String, String> galleryUrls = GalleryUrls.forVersion(data, latest, galleries.findAll(externalId));
        Set<String> keys = variantKeys.resolve(categoryId);
        Optional<String> fingerprint = request.templateMode() == TemplateMode.NONE
                ? Optional.empty()
                : fingerprinter.fingerprint(data, keys, prompt.version().id(), request.language());

        if (fingerprint.isPresent() && request.templateMode() == TemplateMode.AUTO) {
            Optional<Description> fromTemplate = templates.findActive(fingerprint.get())
                    .flatMap(t -> fromTemplate(t, data, prompt, request, galleryUrls));
            if (fromTemplate.isPresent()) {
                descriptions.save(fromTemplate.get());
                return ResultPaths.description(externalId, fromTemplate.get().version());
            }
        }

        Map<LlmStage, String> used = new EnumMap<>(LlmStage.class);
        ResolvedModel model = models.resolve(LlmStage.DESCRIPTION, request.models());
        used.put(LlmStage.DESCRIPTION, model.model().name());
        Generated generated = generate(data, prompt, request.language(), model, galleryUrls);
        DescriptionDraft draft = generated.draft;
        boolean polished = false;
        if (request.polish()) {
            ResolvedModel polishModel = models.resolve(LlmStage.POLISH, request.models());
            used.put(LlmStage.POLISH, polishModel.model().name());
            DescriptionPolisher.Outcome outcome = polisher.polish(draft.sections(), null, polishPrompt(),
                    request.language(), polishModel);
            draft = draft.withSections(outcome.sections()).withExtraWarnings(outcome.warnings());
            polished = outcome.applied() > 0;
        }

        UUID descriptionId = ids.newId();
        List<String> warnings = new ArrayList<>(draft.modelWarnings());
        if (categoryId == null) {
            warnings.add(NO_CATEGORY_WARNING);
        }
        UUID templateId = null;
        if (fingerprint.isPresent()) {
            templateId = createTemplate(fingerprint.get(), request.templateMode(), draft, data, keys, prompt,
                    descriptionId, warnings);
        }
        Description description = new Description(descriptionId, externalId, descriptions.nextVersion(externalId),
                request.language(), data.id(), data.version(), data.contentHash(), prompt.version().id(),
                prompt.version().label(), templateId, draft.title(), draft.sections(), draft.gpsr(), warnings,
                new GenerationInfo(used, polished, false, generated.repairTurns), clock.instant());
        descriptions.save(description);
        return ResultPaths.description(externalId, description.version());
    }

    private StructuredData load(ExternalId externalId, @Nullable Integer version) {
        Optional<StructuredData> data = version == null
                ? structured.findLatest(externalId)
                : structured.findVersion(externalId, version);
        return data.orElseThrow(() -> new NotFoundException("structured data of product",
                externalId + (version == null ? "" : " v" + version)));
    }

    /** Model output plus the number of repair turns it took. */
    private record Generated(DescriptionDraft draft, int repairTurns) {
    }

    private Generated generate(StructuredData data, EffectivePrompt prompt, String language, ResolvedModel model,
            Map<String, String> galleryUrls) {
        List<ProductImage> allowed = data.images().stream().filter(ProductImage::allowedInDescription).toList();
        DescriptionPromptInput first = new DescriptionPromptInput(prompt.version().body(), data, language, allowed,
                List.of(), null);
        DescriptionDraft draft = llm.generateDescription(first, model);
        List<String> violations = validator.validate(draft, data, galleryUrls);
        if (violations.isEmpty()) {
            return new Generated(draft, 0);
        }
        DescriptionPromptInput repair = new DescriptionPromptInput(prompt.version().body(), data, language, allowed,
                violations, draft);
        DescriptionDraft repaired = llm.generateDescription(repair, model);
        List<String> remaining = validator.validate(repaired, data, galleryUrls);
        if (!remaining.isEmpty()) {
            throw new InvalidInputException("DESCRIPTION_INVALID",
                    "the description still breaks " + remaining.size() + " rule(s) after a repair turn", remaining);
        }
        return new Generated(repaired, 1);
    }

    private Optional<Description> fromTemplate(CollectionTemplate template, StructuredData data,
            EffectivePrompt prompt, JobRequest.GenerateDescription request, Map<String, String> galleryUrls) {
        TemplateRenderer.Rendered rendered = templateRenderer.render(template, data);
        if (!rendered.complete()) {
            return Optional.empty();
        }
        DescriptionDraft draft = new DescriptionDraft(rendered.title(), rendered.sections(), template.gpsr(),
                List.of());
        Map<LlmStage, String> used = new EnumMap<>(LlmStage.class);
        List<String> warnings = new ArrayList<>();
        boolean polished = false;
        if (!rendered.needsPolish().isEmpty()) {
            try {
                ResolvedModel polishModel = models.resolve(LlmStage.POLISH, request.models());
                DescriptionPolisher.Outcome outcome = polisher.polish(draft.sections(), rendered.needsPolish(),
                        polishPrompt(), request.language(), polishModel);
                draft = draft.withSections(outcome.sections());
                warnings.addAll(outcome.warnings());
                used.put(LlmStage.POLISH, polishModel.model().name());
                polished = outcome.applied() > 0;
            } catch (DomainException e) {
                warnings.add("inflected values were not polished: " + e.getMessage());
            }
        }
        if (!validator.validate(draft, data, galleryUrls).isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Description(ids.newId(), data.externalId(), descriptions.nextVersion(data.externalId()),
                request.language(), data.id(), data.version(), data.contentHash(), prompt.version().id(),
                prompt.version().label(), template.id(), draft.title(), draft.sections(), draft.gpsr(), warnings,
                new GenerationInfo(used, polished, true, 0), clock.instant()));
    }

    private @Nullable UUID createTemplate(String fingerprint, TemplateMode mode, DescriptionDraft draft,
            StructuredData data, Set<String> keys, EffectivePrompt prompt, UUID descriptionId, List<String> warnings) {
        Optional<CollectionTemplate> existing = templates.findActive(fingerprint);
        if (existing.isPresent() && mode == TemplateMode.AUTO) {
            return null;
        }
        Templatizer.Result result = templatizer.templatise(draft.title(), draft.sections(), data, keys);
        if (result.refused()) {
            warnings.add("collection template not created: " + result.refusal());
            return null;
        }
        existing.ifPresent(t -> templates.save(t.retire()));
        CategoryId categoryId = Objects.requireNonNull(data.categoryId());
        Instant now = clock.instant();
        CollectionTemplate template = new CollectionTemplate(ids.newId(), fingerprint,
                templates.nextVersion(fingerprint),
                categoryId, prompt.version().id(), result.titleTemplate(), result.sections(), draft.gpsr(),
                result.placeholderKeys(), descriptionId, false, now);
        templates.save(template);
        return template.id();
    }

    private String polishPrompt() {
        return prompts.resolve(LlmStage.POLISH, null).version().body();
    }
}
