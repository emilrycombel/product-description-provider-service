package pl.descgen.core.testing;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import pl.descgen.core.application.CategoryAdminService;
import pl.descgen.core.application.CategoryAssigner;
import pl.descgen.core.application.CategoryImportJobHandler;
import pl.descgen.core.application.DescriptionJobHandler;
import pl.descgen.core.application.DescriptionService;
import pl.descgen.core.application.ExtractionJobHandler;
import pl.descgen.core.application.JobQueryService;
import pl.descgen.core.application.JobRunner;
import pl.descgen.core.application.JobSubmitter;
import pl.descgen.core.application.LlmAdminService;
import pl.descgen.core.application.ModelResolver;
import pl.descgen.core.application.OfferAuditJobHandler;
import pl.descgen.core.application.OfferOptimizationJobHandler;
import pl.descgen.core.application.OfferService;
import pl.descgen.core.application.PromptAdminService;
import pl.descgen.core.application.PromptResolver;
import pl.descgen.core.application.StructuredDataService;
import pl.descgen.core.application.TemplateAdminService;
import pl.descgen.core.application.VariantKeyResolver;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.description.Gpsr;
import pl.descgen.core.description.SectionKind;
import pl.descgen.core.extraction.ImageDeduplicator;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.Provenance;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptVersion;

/** The whole core wired with fakes, plus builders for common test data. */
@SuppressWarnings("PMD.ExcessivePublicCount") // the test world exposes every port fake for assertions
public final class CoreWorld {

    public static final Instant T0 = Instant.parse("2026-11-29T10:00:00Z");
    public static final CategoryId ROOT = CategoryId.of("1");
    public static final CategoryId PHONES = CategoryId.of("2");
    public static final CategoryId GLASS = CategoryId.of("3");
    public static final CategoryId CASES = CategoryId.of("4");

    public final InMemoryRepositories.Products products = new InMemoryRepositories.Products();
    public final InMemoryRepositories.Bundles bundles = new InMemoryRepositories.Bundles();
    public final InMemoryRepositories.Structured structured = new InMemoryRepositories.Structured();
    public final InMemoryRepositories.Descriptions descriptions = new InMemoryRepositories.Descriptions();
    public final InMemoryRepositories.Galleries galleries = new InMemoryRepositories.Galleries();
    public final InMemoryRepositories.Templates templates = new InMemoryRepositories.Templates();
    public final InMemoryRepositories.Prompts prompts = new InMemoryRepositories.Prompts();
    public final InMemoryRepositories.Categories categories = new InMemoryRepositories.Categories();
    public final InMemoryRepositories.Memory memory = new InMemoryRepositories.Memory();
    public final InMemoryRepositories.Endpoints endpoints = new InMemoryRepositories.Endpoints();
    public final InMemoryRepositories.Models models = new InMemoryRepositories.Models();
    public final InMemoryRepositories.StageDefaults defaults = new InMemoryRepositories.StageDefaults();
    public final InMemoryJobQueue queue = new InMemoryJobQueue();
    public final InMemoryOffers offers = new InMemoryOffers();
    public final FakeLlmGateway llm = new FakeLlmGateway();
    public final FakePromptFiles promptFiles = new FakePromptFiles();
    public final FakeLlmConfigFiles llmConfigFiles = new FakeLlmConfigFiles();
    public final FakeMedia.Fetcher fetcher = new FakeMedia.Fetcher();
    public final FakeMedia.Fingerprinter fingerprinter = new FakeMedia.Fingerprinter();
    public final FakeMedia.Staging staging = new FakeMedia.Staging();
    public final FakeMedia.DumpReader dumpReader = new FakeMedia.DumpReader();
    public final FakeMedia.SequentialIds ids = new FakeMedia.SequentialIds();
    public final FakeMedia.MutableClock clock = new FakeMedia.MutableClock(T0);

    public final ModelResolver modelResolver = new ModelResolver(models, endpoints, defaults);
    public final PromptResolver promptResolver = new PromptResolver(prompts, categories);
    public final VariantKeyResolver variantKeyResolver = new VariantKeyResolver(categories);
    public final CategoryAssigner assigner = new CategoryAssigner(categories, memory, llm);
    public final JobSubmitter submitter = new JobSubmitter(queue, ids, clock);
    public final ExtractionJobHandler extraction;
    public final DescriptionJobHandler description;
    public final CategoryImportJobHandler categoryImport;
    public final OfferAuditJobHandler offerAudit;
    public final OfferOptimizationJobHandler offerOptimization;
    public final OfferService offerService;
    public final JobRunner runner;
    public final StructuredDataService structuredService;
    public final DescriptionService descriptionService;
    public final LlmAdminService llmAdmin;
    public final PromptAdminService promptAdmin;
    public final CategoryAdminService categoryAdmin;
    public final TemplateAdminService templateAdmin;
    public final JobQueryService jobQueries;

    public CoreWorld() {
        this(Map.of());
    }

    public CoreWorld(Map<String, Integer> supplierPriorities) {
        extraction = new ExtractionJobHandler(products, bundles, structured, galleries, fetcher, fingerprinter, llm,
                modelResolver, promptResolver, assigner, FakeMedia.suppliers(supplierPriorities), ids, clock,
                ImageDeduplicator.DEFAULT_MAX_DISTANCE);
        description = new DescriptionJobHandler(structured, descriptions, templates, galleries, llm, modelResolver,
                promptResolver, variantKeyResolver, ids, clock);
        categoryImport = new CategoryImportJobHandler(staging, dumpReader, categories, clock);
        offerAudit = new OfferAuditJobHandler(offers, structured, fetcher, llm, modelResolver, promptResolver,
                submitter, clock);
        offerOptimization = new OfferOptimizationJobHandler(offers, structured, fetcher, llm, modelResolver,
                promptResolver, queue, clock);
        runner = new JobRunner(queue, List.of(extraction, description, categoryImport, offerAudit, offerOptimization),
                clock, 3, Duration.ofSeconds(10));
        offers.claims = queue::holds;
        offerService = new OfferService(offers, structured, fetcher, queue, submitter, ids, clock);
        structuredService = new StructuredDataService(structured, galleries, assigner, submitter, ids, clock);
        descriptionService = new DescriptionService(descriptions, structured, galleries, submitter);
        llmAdmin = new LlmAdminService(endpoints, models, defaults, llm, llmConfigFiles);
        promptAdmin = new PromptAdminService(prompts, categories, promptResolver, ids, clock, promptFiles);
        categoryAdmin = new CategoryAdminService(categories, staging, submitter, variantKeyResolver, clock);
        templateAdmin = new TemplateAdminService(templates);
        jobQueries = new JobQueryService(queue);
    }

    /** Category tree, one endpoint, models and defaults for every stage, default prompts. */
    public CoreWorld configured() {
        categories.add(new Category(ROOT, null, "Elektronika", "Elektronika", false, false))
                .add(new Category(PHONES, ROOT, "Telefony i Akcesoria", "Elektronika > Telefony i Akcesoria",
                        false, false))
                .add(new Category(GLASS, PHONES, "Szkła hartowane",
                        "Elektronika > Telefony i Akcesoria > Szkła hartowane screen protector glass", true, false))
                .add(new Category(CASES, PHONES, "Etui", "Elektronika > Telefony i Akcesoria > Etui case", true,
                        false));
        endpoints.save(new LlmEndpoint("lmstudio", LlmProvider.LM_STUDIO, URI.create("http://localhost:1234/v1"),
                null, Map.of(), Duration.ofSeconds(60), 2, 1));
        models.save(new LlmModel("vision", "lmstudio", "qwen2.5-vl-7b-instruct", ModelParameters.DEFAULT,
                Set.of(Capability.VISION, Capability.JSON_SCHEMA), 1));
        models.save(new LlmModel("writer", "lmstudio", "writer-model", ModelParameters.DEFAULT,
                Set.of(Capability.JSON_SCHEMA), 1));
        models.save(new LlmModel("polisher", "lmstudio", "bielik", ModelParameters.DEFAULT, Set.of(), 1));
        defaults.set(LlmStage.EXTRACTION, "vision");
        defaults.set(LlmStage.DESCRIPTION, "writer");
        defaults.set(LlmStage.POLISH, "polisher");
        for (LlmStage stage : LlmStage.values()) {
            prompt("default-" + stage.name().toLowerCase(java.util.Locale.ROOT), stage, true, "Prompt for " + stage);
        }
        return this;
    }

    public PromptVersion prompt(String name, LlmStage stage, boolean isDefault, String body) {
        Prompt prompt = new Prompt(ids.newId(), name, stage, isDefault);
        prompts.save(prompt);
        PromptVersion version = new PromptVersion(ids.newId(), prompt.id(), name, 1, body, clock.instant());
        prompts.saveVersion(version);
        return version;
    }

    /** Stores structured data version 1 (or next) for the product. */
    public StructuredData storeData(String externalId, CategoryId categoryId, Map<String, List<String>> facts) {
        List<Fact> list = new ArrayList<>();
        new TreeMap<>(facts).forEach((k, v) -> list.add(new Fact(k, v, null, List.of(Provenance.manual()), 1.0)));
        ExternalId id = ExternalId.of(externalId);
        StructuredData data = new StructuredData(ids.newId(), id, structured.nextVersion(id), UUID.randomUUID(),
                categoryId, list, List.of(), List.of(), List.of(), Map.of(), clock.instant());
        structured.save(data);
        return data;
    }

    public static Map<String, List<String>> glassFacts(String model, String color, String ean) {
        return Map.of("productType", List.of("tempered glass screen protector"), "brand", List.of("Spigen"),
                "series", List.of("AluminaCore"), "hardness", List.of("9H"), "compatibleModels", List.of(model),
                "color", List.of(color), "ean", List.of(ean));
    }

    public static Gpsr gpsr() {
        return new Gpsr(List.of("Nie połykać."), List.of("Uważaj na ostre krawędzie."),
                "Nie połykać.\nUważaj na ostre krawędzie.", null, null, Gpsr.VerificationStatus.REQUIRES_REVIEW);
    }

    /** A valid draft for a glass product with the given model, colour and EAN. */
    public static DescriptionDraft glassDraft(String model, String color, String ean) {
        return new DescriptionDraft("Szkło hartowane do " + model + " Spigen 9H " + color,
                List.of(
                        new DescriptionSection("intro", SectionKind.INTRO, null, List.of(new DescriptionItem.Text(
                                "<h1>Szkło hartowane Spigen AluminaCore</h1><h2>Do " + model + " – " + color
                                        + "</h2><p>Pomaga chronić ekran.</p>")), List.of("brand", "series")),
                        new DescriptionSection("features", SectionKind.FEATURES, null, List.of(new DescriptionItem.Text(
                                "<p><b>Najważniejsze cechy:</b></p><ul><li><b>Kolor:</b> " + color
                                        + "</li><li><b>EAN:</b> " + ean + "</li></ul>")), List.of("color", "ean")),
                        new DescriptionSection("feature.hardness", SectionKind.FEATURE, "hardness",
                                List.of(new DescriptionItem.Text(
                                        "<h2>⭐ Twardość 9H</h2><p><b>Ogranicza ryzyko zarysowań.</b></p>")),
                                List.of("hardness"))),
                gpsr(), List.of());
    }
}
