package pl.descgen.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.category.CategoryNode;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.RawJson;
import pl.descgen.core.description.Description;
import pl.descgen.core.description.DescriptionDraft;
import pl.descgen.core.description.GenerationInfo;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobError;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.job.JobType;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferContent;
import pl.descgen.core.offer.OfferImage;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferStepResult;
import pl.descgen.core.offer.OfferVersion;
import pl.descgen.core.port.out.CategoryRepository;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.Provenance;
import pl.descgen.core.product.SourceBundle;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptVersion;
import pl.descgen.core.template.CollectionTemplate;
import pl.descgen.core.template.TemplateMode;
import pl.descgen.core.testing.CoreWorld;

@Testcontainers
class JooqRepositoriesIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:19");

    private static DSLContext dsl;

    private final Instant now = Instant.parse("2026-11-29T10:00:00Z");
    private final ExternalId product = ExternalId.of("P-1");

    @BeforeAll
    static void migrate() {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .load().migrate();
        PGSimpleDataSource ds = new PGSimpleDataSource();
        ds.setURL(POSTGRES.getJdbcUrl());
        ds.setUser(POSTGRES.getUsername());
        ds.setPassword(POSTGRES.getPassword());
        dsl = DSL.using(ds, SQLDialect.POSTGRES);
    }

    @BeforeEach
    void clean() {
        dsl.execute("TRUNCATE offer_version, offer_image, job, description, collection_template, gallery_url, "
                + "structured_data, source_bundle, "
                + "product, category_prompt, prompt_version, prompt, llm_stage_default, llm_model, llm_endpoint, "
                + "category_memory, category_variant_keys, allegro_category CASCADE");
    }

    private JooqCatalogRepositories catalog() {
        JooqCatalogRepositories catalog = new JooqCatalogRepositories(dsl);
        catalog.replaceAll(List.of(
                new Category(CategoryId.of("1"), null, "Elektronika", "Elektronika", false, false),
                new Category(CategoryId.of("2"), CategoryId.of("1"),
                        "Telefony", "Elektronika > Telefony", false, false),
                new Category(CategoryId.of("3"), CategoryId.of("2"), "Szkła hartowane",
                        "Elektronika > Telefony > Szkła hartowane", true, false),
                new Category(CategoryId.of("4"), CategoryId.of("2"), "Etui", "Elektronika > Telefony > Etui", true,
                        false)), now);
        return catalog;
    }

    @Test
    void categoriesChainsSearchImportAndSettings() {
        JooqCatalogRepositories catalog = catalog();

        assertThat(catalog.chain(CategoryId.of("3"))).extracting(CategoryId::value).containsExactly("3", "2", "1");
        assertThat(catalog.chain(CategoryId.of("404"))).isEmpty();
        assertThat(catalog.assignableLeaves()).extracting(c -> c.id().value()).contains("3")
                .allSatisfy(id -> assertThat(catalog.find(CategoryId.of(id)).orElseThrow().assignable()).isTrue());
        assertThat(catalog.count()).isEqualTo(4);

        CategoryRepository.ImportStats stats = catalog.replaceAll(List.of(
                new Category(CategoryId.of("1"), null, "Elektronika", "Elektronika", false, false),
                new Category(CategoryId.of("3"), CategoryId.of("1"), "Szkła", "Elektronika > Szkła", true, false),
                new Category(CategoryId.of("9"), CategoryId.of("1"), "Nowa", "Elektronika > Nowa", true, false)),
                now.plusSeconds(60));
        assertThat(stats).isEqualTo(new CategoryRepository.ImportStats(1, 1, 2));
        assertThat(catalog.find(CategoryId.of("4")).orElseThrow().retired()).isTrue();

        catalog.setVariantKeys(CategoryId.of("3"), Set.of("color", "ean"));
        assertThat(catalog.findVariantKeys(CategoryId.of("3"))).contains(Set.of("color", "ean"));
        catalog.clearVariantKeys(CategoryId.of("3"));
        assertThat(catalog.findVariantKeys(CategoryId.of("3"))).isEmpty();

        catalog.remember("spigen||glass", CategoryId.of("3"));
        catalog.remember("spigen||glass", CategoryId.of("9"));
        assertThat(catalog.find("spigen||glass")).contains(CategoryId.of("9"));
        // a second import at the same instant still retires what it leaves out
        catalog.replaceAll(List.of(new Category(CategoryId.of("1"), null, "Elektronika", "Elektronika", false,
                false)), now.plusSeconds(60));
        assertThat(catalog.find(CategoryId.of("9")).orElseThrow().retired()).isTrue();
        assertThat(catalog.find(CategoryId.of("1")).orElseThrow().retired()).isFalse();
    }

    @Test
    void categoriesCanBeBrowsedSearchedAndEditedInPlace() {
        JooqCatalogRepositories catalog = catalog();
        catalog.saveAll(List.of(new Category(CategoryId.of("5"), CategoryId.of("4"), "Łańcuszki do etui",
                "Elektronika > Telefony > Etui > Łańcuszki do etui", true, false)), now);

        assertThat(catalog.children(null)).extracting(n -> n.category().id().value(), CategoryNode::children)
                .containsExactly(tuple("1", 1));
        assertThat(catalog.children(CategoryId.of("2"))).extracting(n -> n.category().name(), CategoryNode::children)
                .containsExactly(tuple("Etui", 1), tuple("Szkła hartowane", 0));
        assertThat(catalog.descendants(CategoryId.of("2"))).extracting(c -> c.id().value())
                .containsExactly("4", "5", "3");
        assertThat(catalog.descendants(CategoryId.of("3"))).isEmpty();
        assertThat(catalog.all()).hasSize(5).first().satisfies(c -> assertThat(c.parentId()).isNull());

        catalog.saveAll(List.of(new Category(CategoryId.of("4"), CategoryId.of("2"), "Etui i pokrowce",
                "Elektronika > Telefony > Etui i pokrowce", false, true)), now);
        assertThat(catalog.find(CategoryId.of("4"))).hasValueSatisfying(c -> {
            assertThat(c.name()).isEqualTo("Etui i pokrowce");
            assertThat(c.leaf()).isFalse();
            assertThat(c.retired()).isTrue();
        });
        assertThat(catalog.count()).isEqualTo(5);
    }

    @Test
    void categoryEditsRunInOneTransactionAndImportsKeepRetiredFlags() {
        JooqCatalogRepositories catalog = catalog();
        Category renamed = new Category(CategoryId.of("2"), CategoryId.of("1"), "Telefony!",
                "Elektronika > Telefony!", false, false);

        assertThatThrownBy(() -> catalog.exclusively(() -> {
            catalog.saveAll(List.of(renamed), now);
            assertThat(catalog.find(CategoryId.of("2"))).contains(renamed);
            throw new IllegalStateException("edit failed after its write");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(catalog.find(CategoryId.of("2")).orElseThrow().name()).isEqualTo("Telefony");

        int children = catalog.exclusively(() -> catalog.exclusively(
                () -> catalog.children(CategoryId.of("2")).size()));
        assertThat(children).isEqualTo(2);

        catalog.replaceAll(List.of(
                new Category(CategoryId.of("1"), null, "Elektronika", "Elektronika", false, false),
                new Category(CategoryId.of("3"), CategoryId.of("1"), "Szkła", "Elektronika > Szkła", true, true)),
                now);
        assertThat(catalog.find(CategoryId.of("3")).orElseThrow().retired()).isTrue();
        assertThat(catalog.find(CategoryId.of("1")).orElseThrow().retired()).isFalse();
    }

    @Test
    void promptsVersionsDefaultsAndAssignments() {
        JooqCatalogRepositories catalog = catalog();
        Prompt first = new Prompt(UUID.randomUUID(), "default-description", LlmStage.DESCRIPTION, true);
        Prompt second = new Prompt(UUID.randomUUID(), "phones", LlmStage.DESCRIPTION, false);
        catalog.save(first);
        catalog.save(second);
        catalog.saveVersion(new PromptVersion(UUID.randomUUID(), second.id(), "phones", 1, "v1", now));
        catalog.saveVersion(new PromptVersion(UUID.randomUUID(), second.id(), "phones", 2, "v2", now));
        catalog.assign(CategoryId.of("2"), second.id());
        assertThat(catalog.assignments()).containsExactly(Map.entry(CategoryId.of("2"), second.id()));

        assertThat(catalog.findDefault(LlmStage.DESCRIPTION)).contains(first);
        assertThat(catalog.latestVersion(second.id()).orElseThrow().body()).isEqualTo("v2");
        assertThat(catalog.versions(second.id())).extracting(PromptVersion::label).containsExactly("phones@1",
                "phones@2");
        assertThat(catalog.findAssigned(CategoryId.of("2"))).contains(second);
        catalog.save(new Prompt(second.id(), "phones", LlmStage.DESCRIPTION, true));
        assertThat(catalog.findDefault(LlmStage.DESCRIPTION).orElseThrow().name()).isEqualTo("phones");
        catalog.unassign(CategoryId.of("2"));
        assertThat(catalog.assignments()).isEmpty();
        assertThat(catalog.findAssigned(CategoryId.of("2"))).isEmpty();
        assertThat(catalog.list()).hasSize(2);
        assertThat(catalog.findByName("nope")).isEmpty();
    }

    @Test
    void structuredDataDescriptionsAndTemplates() {
        catalog();
        JooqCatalogRepositories prompts = new JooqCatalogRepositories(dsl);
        Prompt prompt = new Prompt(UUID.randomUUID(), "d", LlmStage.DESCRIPTION, true);
        prompts.save(prompt);
        PromptVersion version = new PromptVersion(UUID.randomUUID(), prompt.id(), "d", 1, "body", now);
        prompts.saveVersion(version);
        assertThatThrownBy(() -> prompts.saveVersion(new PromptVersion(UUID.randomUUID(), prompt.id(), "d", 1,
                "concurrent edit", now))).isInstanceOf(ConflictException.class).hasMessageContaining("retry");
        JooqProductRepositories products = new JooqProductRepositories(dsl);
        JooqDescriptionRepositories descriptions = new JooqDescriptionRepositories(dsl);

        products.ensureExists(product, now);
        products.ensureExists(product, now);
        UUID bundle = UUID.randomUUID();
        products.save(bundle, product, List.of(new SourceBundle("s", "pl", List.of("t"), List.of(), List.of())), "h",
                now);
        StructuredData data = new StructuredData(UUID.randomUUID(), product, products.nextVersion(product), bundle,
                CategoryId.of("3"), List.of(new Fact("brand", List.of("Spigen"), null, List.of(Provenance.manual()),
                        1.0)), List.of(), List.of(), List.of("w"), Map.of(LlmStage.EXTRACTION, "m"), now);
        products.save(data);
        products.set(product, "img-1", "https://a/1.jpg");
        products.set(product, "img-1", "https://a/2.jpg");

        assertThat(products.exists(product)).isTrue();
        assertThat(products.find(bundle)).hasSize(1);
        assertThat(products.findLatest(product)).contains(data);
        assertThat(products.findVersion(product, 1)).contains(data);
        assertThat(products.findById(data.id())).contains(data);
        assertThat(products.versions(product)).singleElement().satisfies(v -> {
            assertThat(v.version()).isEqualTo(1);
            assertThat(v.categoryId()).isEqualTo(CategoryId.of("3"));
            assertThat(v.facts()).isEqualTo(1);
            assertThat(v.conflicts()).isZero();
            assertThat(v.warnings()).isEqualTo(1);
            assertThat(v.createdAt()).isEqualTo(now);
        });
        assertThat(products.versions(ExternalId.of("nobody"))).isEmpty();
        assertThat(products.nextVersion(product)).isEqualTo(2);
        assertThat(products.findAll(product)).containsEntry("img-1", "https://a/2.jpg");
        products.replaceAll(product, Map.of("img-2", "https://a/3.jpg"));
        assertThat(products.findAll(product)).containsExactly(Map.entry("img-2", "https://a/3.jpg"));
        // another row (new id) for the same product and version: the unique version index, not the key, refuses it
        StructuredData concurrent = data.withFacts(UUID.randomUUID(), data.version(), data.facts(), now);
        assertThatThrownBy(() -> products.save(concurrent)).isInstanceOf(ConflictException.class);

        DescriptionDraft draft = CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457");
        CollectionTemplate template = new CollectionTemplate(UUID.randomUUID(), "fp", 1, CategoryId.of("3"),
                version.id(), draft.title(), draft.sections(), draft.gpsr(), Set.of("color"), UUID.randomUUID(),
                false, now);
        descriptions.save(template);
        Description description = new Description(UUID.randomUUID(), product, descriptions.nextVersion(product),
                "pl-PL", data.id(), 1, data.contentHash(), version.id(), "d@1", template.id(), draft.title(),
                draft.sections(), draft.gpsr(), List.of(), new GenerationInfo(Map.of(LlmStage.DESCRIPTION, "m"), true,
                        false, 0), now);
        descriptions.save(description);

        assertThat(descriptions.findLatest(product)).contains(description);
        assertThat(descriptions.findVersion(product, 1)).contains(description);
        assertThat(descriptions.versions(product)).containsExactly(
                pl.descgen.core.description.DescriptionSummary.of(description));
        assertThat(descriptions.findActive("fp")).contains(template);
        assertThat(descriptions.nextVersion("fp")).isEqualTo(2);
        descriptions.save(template.retire());
        assertThat(descriptions.findActive("fp")).isEmpty();
        assertThat(descriptions.find(template.id()).orElseThrow().retired()).isTrue();
        assertThat(descriptions.list(10, 0)).hasSize(1);
        Description concurrentDescription = new Description(UUID.randomUUID(), description.externalId(),
                description.version(), description.language(), description.structuredDataId(),
                description.structuredDataVersion(), description.structuredDataHash(), description.promptVersionId(),
                description.promptLabel(), null, description.title(), description.sections(), description.gpsr(),
                description.warnings(), description.generation(), now);
        assertThatThrownBy(() -> descriptions.save(concurrentDescription)).isInstanceOf(ConflictException.class);
    }

    @Test
    void otherDatabaseErrorsAreNotReportedAsConflicts() {
        JooqProductRepositories products = new JooqProductRepositories(dsl);
        JooqDescriptionRepositories descriptions = new JooqDescriptionRepositories(dsl);
        ExternalId unknown = ExternalId.of("UNKNOWN");
        StructuredData orphan = new StructuredData(UUID.randomUUID(), unknown, 1, UUID.randomUUID(),
                CategoryId.of("3"), List.of(), List.of(), List.of(), List.of(), Map.of(), now);
        DescriptionDraft draft = CoreWorld.glassDraft("iPhone 16", "czarny", "5901234123457");
        Description orphanDescription = new Description(UUID.randomUUID(), unknown, 1, "pl-PL", orphan.id(), 1,
                orphan.contentHash(), UUID.randomUUID(), "d@1", null, draft.title(), draft.sections(), draft.gpsr(),
                List.of(), new GenerationInfo(Map.of(LlmStage.DESCRIPTION, "m"), true, false, 0), now);

        assertThat(descriptions.nextVersion(unknown)).isEqualTo(1);
        assertThat(descriptions.nextVersion("no-such-fingerprint")).isEqualTo(1);
        // foreign-key violations are failures, not version clashes
        assertThatThrownBy(() -> products.save(orphan))
                .isInstanceOf(DataAccessException.class).isNotInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> descriptions.save(orphanDescription))
                .isInstanceOf(DataAccessException.class).isNotInstanceOf(ConflictException.class);
    }

    @Test
    void structuredDataMayHaveNoCategoryYet() {
        JooqProductRepositories products = new JooqProductRepositories(dsl);
        products.ensureExists(product, now);
        UUID bundle = UUID.randomUUID();
        products.save(bundle, product, List.of(new SourceBundle("s", "pl", List.of("t"), List.of(), List.of())), "h",
                now);
        StructuredData data = new StructuredData(UUID.randomUUID(), product, 1, bundle, null, List.of(), List.of(),
                List.of(), List.of(), Map.of(), now);

        products.save(data);

        assertThat(products.findLatest(product)).contains(data);
    }

    @Test
    void endpointsWithoutApiKeysAreStoredAsSuch() {
        JooqLlmEndpointRepository endpoints = new JooqLlmEndpointRepository(dsl,
                new AesGcmSecretCipher(Base64.getEncoder().encodeToString(new byte[32])));
        LlmEndpoint local = new LlmEndpoint("local", LlmProvider.LM_STUDIO,
                URI.create("http://lmstudio.internal:1234/v1"),
                null, Map.of(), Duration.ofSeconds(5), 1, 0);

        endpoints.save(local);

        assertThat(endpoints.find("local")).contains(local);
    }

    @Test
    void llmConfigurationWithEncryptedKeys() {
        AesGcmSecretCipher cipher = new AesGcmSecretCipher(Base64.getEncoder().encodeToString(new byte[32]));
        JooqLlmEndpointRepository endpoints = new JooqLlmEndpointRepository(dsl, cipher);
        JooqLlmModelRepository models = new JooqLlmModelRepository(dsl);
        JooqStageDefaultRepository defaults = new JooqStageDefaultRepository(dsl);
        LlmEndpoint endpoint = new LlmEndpoint("openai", LlmProvider.OPENAI, URI.create("https://api.openai.com/v1"),
                new ApiKey("sk-1"), Map.of("X-Org", "o"), Duration.ofSeconds(30), 3, 1);
        LlmModel model = new LlmModel("gpt", "openai", "gpt-x", new ModelParameters(0.3, 2000, 2),
                Set.of(Capability.VISION, Capability.JSON_SCHEMA), 1);

        endpoints.save(endpoint);
        endpoints.save(endpoint.withVersion(2));
        models.save(model);
        defaults.set(LlmStage.DESCRIPTION, "gpt");

        assertThat(endpoints.find("openai")).contains(endpoint.withVersion(2));
        assertThat(dsl.fetchValue("select encode(api_key_enc, 'escape') from llm_endpoint")).asString()
                .doesNotContain("sk-1");
        assertThat(endpoints.list()).hasSize(1);
        assertThat(models.find("gpt")).contains(model);
        assertThat(models.listByEndpoint("openai")).containsExactly(model);
        assertThat(defaults.findAll()).containsEntry(LlmStage.DESCRIPTION, "gpt");
        assertThat(defaults.find(LlmStage.DESCRIPTION)).contains("gpt");
        defaults.clear(LlmStage.DESCRIPTION);
        models.delete("gpt");
        endpoints.delete("openai");
        assertThat(models.list()).isEmpty();
        assertThat(endpoints.find("openai")).isEmpty();
    }

    @Test
    void offerVersionsKeepTheirContentAndAnalysis() {
        JooqOfferRepository offers = new JooqOfferRepository(dsl);
        ExternalId offer = ExternalId.of("1728");
        OfferContent content = new OfferContent("Szkło hartowane do iPhone 16 Pro",
                new RawJson("{\"sections\":[]}"), List.of(OfferImage.ofUrl(0, URI.create("https://a.example/1.jpg")),
                        OfferImage.inline(1, "abc", "image/png")), "10532", new RawJson("{\"a\":1}"), null, null,
                null, ExternalId.of("SKU-1"), 3);
        OfferVersion first = OfferVersion.ingested(UUID.randomUUID(), offer, 1, content,
                ModelSelection.of(LlmStage.OFFER_AUDIT, "gpt"), false, now);
        offers.insert(first, Map.of("abc", new ImageBlob(new byte[] {1, 2}, "image/png")));
        offers.insert(OfferVersion.ingested(UUID.randomUUID(), ExternalId.of("other"), 1, content, ModelSelection.NONE,
                false, now.plusSeconds(5)), Map.of("abc", new ImageBlob(new byte[] {9}, "image/png")));
        // a clashing version stores none of its images
        assertThatThrownBy(() -> offers.insert(first, Map.of("def", new ImageBlob(new byte[] {3}, "image/png"))))
                .isInstanceOf(ConflictException.class);
        assertThat(offers.findImage("def")).isEmpty();
        assertThat(offers.findImage("abc").orElseThrow().bytes()).containsExactly(1, 2);

        JooqJobQueue queue = new JooqJobQueue(dsl);
        UUID auditJob = UUID.randomUUID();
        UUID optimizationJob = UUID.randomUUID();
        queue.enqueue(Job.queued(auditJob, JobType.AUDIT_OFFER, offer, "a", new JobRequest.AuditOffer(1), now));
        Job claim = queue.claimNext(now).orElseThrow();
        Job stale = new Job(claim.id(), claim.type(), claim.externalId(), claim.requestHash(), claim.status(),
                claim.request(), null, null, claim.attempts() - 1, claim.runAfter(), claim.createdAt(), null);
        offers.attachAuditJob(offer, 1, auditJob);
        assertThat(offers.attachOptimizationJob(offer, 1, optimizationJob, stale)).isFalse();
        assertThat(offers.attachOptimizationJob(offer, 1, optimizationJob, claim)).isTrue();
        assertThat(offers.attachOptimizationJob(offer, 1, UUID.randomUUID(), claim)).isFalse();
        // follow-up work is queued only under a held claim
        Job followUp = Job.queued(optimizationJob, JobType.OPTIMIZE_OFFER, offer, "o", new JobRequest.OptimizeOffer(1),
                now);
        assertThat(queue.enqueueUnderClaim(followUp, stale)).isFalse();
        assertThat(queue.find(optimizationJob)).isEmpty();
        assertThat(queue.enqueueUnderClaim(followUp, claim)).isTrue();
        assertThat(queue.find(optimizationJob)).isPresent();
        OfferStepResult<OfferAudit> audit = new OfferStepResult<>(new OfferAudit(new RawJson("{\"quality_score\":74}"),
                74, 80, 70, null, "MINOR", "KEEP", "TEXT_ONLY"), "gpt", 2, "default-offer_audit@1", now, List.of("x"));
        OfferStepResult<OfferOptimization> optimization = new OfferStepResult<>(new OfferOptimization(
                new RawJson("{}"), "IMPROVE_TITLE", "Nowy tytuł szkła hartowanego",
                List.of(new OfferOptimization.Section(List.of(new OfferOptimization.Item("TEXT", "<p>a</p>"))))),
                "gpt", 2, "default-offer_optimization@1", now, List.of());
        // an attempt that lost its claim stores nothing; the first result of the current one stays
        assertThat(offers.saveAudit(offer, 1, audit, stale)).isFalse();
        assertThat(offers.findVersion(offer, 1).orElseThrow().audit()).isNull();
        assertThat(offers.saveAudit(offer, 1, audit, claim)).isTrue();
        assertThat(offers.saveOptimization(offer, 1, optimization, stale)).isFalse();
        assertThat(offers.saveOptimization(offer, 1, optimization, claim)).isTrue();
        OfferStepResult<OfferAudit> late = new OfferStepResult<>(audit.answer(), "other", 1, "p@1", now, List.of());
        assertThat(offers.saveAudit(offer, 1, late, claim)).isFalse();
        assertThat(offers.saveOptimization(offer, 1, new OfferStepResult<>(optimization.answer(), "other", 1, "p@1",
                now, List.of()), claim)).isFalse();
        offers.insert(OfferVersion.ingested(UUID.randomUUID(), offer, 2, content, ModelSelection.NONE, true,
                now.plusSeconds(10)), Map.of());

        OfferVersion stored = offers.findVersion(offer, 1).orElseThrow();
        assertThat(stored.content()).isEqualTo(content);
        assertThat(stored.contentHash()).isEqualTo(content.hash());
        assertThat(stored.models()).isEqualTo(ModelSelection.of(LlmStage.OFFER_AUDIT, "gpt"));
        assertThat(stored.auditJobId()).isEqualTo(auditJob);
        assertThat(stored.optimizationJobId()).isEqualTo(optimizationJob);
        assertThat(stored.audit()).isEqualTo(audit);
        assertThat(stored.optimization()).isEqualTo(optimization);
        assertThat(offers.findLatest(offer).orElseThrow().version()).isEqualTo(2);
        assertThat(offers.findLatest(offer).orElseThrow().forced()).isTrue();
        assertThat(offers.versions(offer)).extracting(OfferVersion::version).containsExactly(2, 1);
        assertThat(offers.latestPerOffer(10)).extracting(v -> v.offerId().value() + "@" + v.version())
                .containsExactly("1728@2", "other@1");
        assertThat(offers.latestPerOffer(1)).hasSize(1);
        assertThat(offers.findVersion(offer, 9)).isEmpty();

        // a version can be stored with its analysis, e.g. when copied
        OfferVersion full = new OfferVersion(UUID.randomUUID(), ExternalId.of("full"), 1, content.hash(), content,
                ModelSelection.NONE, false, now, auditJob, optimizationJob, audit, optimization);
        offers.insert(full, Map.of());
        assertThat(offers.findLatest(ExternalId.of("full"))).contains(full);

        assertThat(offers.findImage("nope")).isEmpty();
    }

    @Test
    void aClaimEndedConcurrentlyBlocksTheWriteItGuards() throws Exception {
        JooqOfferRepository offers = new JooqOfferRepository(dsl);
        JooqJobQueue queue = new JooqJobQueue(dsl);
        ExternalId offer = ExternalId.of("race");
        OfferContent content = new OfferContent("Szkło hartowane do iPhone 16 Pro", new RawJson("{\"sections\":[]}"),
                List.of(), null, null, null, null, null, null, null);
        offers.insert(OfferVersion.ingested(UUID.randomUUID(), offer, 1, content, ModelSelection.NONE, false, now),
                Map.of());
        queue.enqueue(Job.queued(UUID.randomUUID(), JobType.AUDIT_OFFER, offer, "a", new JobRequest.AuditOffer(1),
                now));
        Job claim = queue.claimNext(now).orElseThrow();
        OfferStepResult<OfferAudit> audit = new OfferStepResult<>(new OfferAudit(new RawJson("{}"), 74, 80, 70, null,
                "MINOR", "KEEP", "TEXT_ONLY"), "gpt", 1, "p@1", now, List.of());

        CountDownLatch requeued = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread requeue = new Thread(() -> dsl.transaction(configuration -> {
            DSL.using(configuration).update(Db.Job.T).set(Db.Job.STATUS, JobStatus.QUEUED.name())
                    .where(Db.Job.ID.eq(claim.id())).execute();
            requeued.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
        }));
        requeue.start();
        assertThat(requeued.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<Boolean> save = CompletableFuture.supplyAsync(() -> offers.saveAudit(offer, 1, audit, claim));
        Thread.sleep(300);
        // the write waits for the transaction that is ending the claim
        assertThat(save).isNotDone();
        release.countDown();
        requeue.join(10_000);

        assertThat(save.get(10, TimeUnit.SECONDS)).isFalse();
        assertThat(offers.findVersion(offer, 1).orElseThrow().audit()).isNull();
    }

    @Test
    void insertIfAbsentLeavesExistingRowsAlone() {
        AesGcmSecretCipher cipher = new AesGcmSecretCipher(Base64.getEncoder().encodeToString(new byte[32]));
        JooqLlmEndpointRepository endpoints = new JooqLlmEndpointRepository(dsl, cipher);
        JooqLlmModelRepository models = new JooqLlmModelRepository(dsl);
        JooqStageDefaultRepository defaults = new JooqStageDefaultRepository(dsl);
        LlmEndpoint endpoint = new LlmEndpoint("lan", LlmProvider.LM_STUDIO, URI.create("http://localhost:1234/v1"),
                null, Map.of(), Duration.ofSeconds(30), 1, 1);
        LlmModel model = new LlmModel("m", "lan", "first", ModelParameters.DEFAULT, Set.of(), 1);

        assertThat(endpoints.insertIfAbsent(endpoint)).isTrue();
        assertThat(endpoints.insertIfAbsent(new LlmEndpoint("lan", LlmProvider.LITELLM,
                URI.create("http://localhost:4000/v1"), null, Map.of(), Duration.ofSeconds(5), 2, 1))).isFalse();
        assertThat(models.insertIfAbsent(model)).isTrue();
        assertThat(models.insertIfAbsent(new LlmModel("m", "lan", "second", ModelParameters.DEFAULT, Set.of(), 1)))
                .isFalse();
        assertThat(defaults.setIfAbsent(LlmStage.POLISH, "m")).isTrue();
        assertThat(defaults.setIfAbsent(LlmStage.POLISH, "other")).isFalse();

        assertThat(endpoints.find("lan")).contains(endpoint);
        assertThat(models.find("m")).contains(model);
        assertThat(defaults.find(LlmStage.POLISH)).contains("m");
    }

    @Test
    void jobQueueClaimsRetriesAndEnforcesOneActiveJob() {
        JooqJobQueue queue = new JooqJobQueue(dsl);
        JobRequest request = new JobRequest.GenerateDescription(null, "pl-PL", ModelSelection.NONE, false,
                TemplateMode.AUTO);
        Job job = Job.queued(UUID.randomUUID(), JobType.GENERATE_DESCRIPTION, product, "h", request, now);
        Job importJob = Job.queued(UUID.randomUUID(), JobType.IMPORT_CATEGORIES, null, "i",
                new JobRequest.ImportCategories("f"), now.plusSeconds(1));

        queue.enqueue(job);
        queue.enqueue(importJob);
        assertThatThrownBy(() -> queue.enqueue(Job.queued(UUID.randomUUID(), JobType.GENERATE_DESCRIPTION, product,
                "other", request, now))).isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.relatedId()).contains(job.id().toString()));
        assertThat(queue.findActive(null, JobType.IMPORT_CATEGORIES)).isPresent();

        Job claimed = queue.claimNext(now).orElseThrow();
        assertThat(claimed.id()).isEqualTo(job.id());
        assertThat(claimed.status()).isEqualTo(JobStatus.RUNNING);
        assertThat(claimed.attempts()).isEqualTo(1);
        assertThat(claimed.request()).isEqualTo(request);
        assertThat(queue.claimNext(now)).isEmpty();

        assertThat(queue.retry(claimed, new JobError("TRANSIENT_FAILURE", "x", List.of()), now.plusSeconds(10)))
                .isTrue();
        Job importClaim = queue.claimNext(now.plusSeconds(5)).orElseThrow();
        assertThat(importClaim.id()).isEqualTo(importJob.id());
        Job second = queue.claimNext(now.plusSeconds(11)).orElseThrow();
        assertThat(second.attempts()).isEqualTo(2);
        // the first claim is outdated once the job was claimed again
        assertThat(queue.succeed(claimed, "/stale", now.plusSeconds(12))).isFalse();
        assertThat(queue.succeed(second, "/x", now.plusSeconds(12))).isTrue();
        assertThat(queue.fail(importClaim, new JobError("E", "m", List.of("d")), now.plusSeconds(12))).isTrue();
        assertThat(queue.fail(importClaim, new JobError("E", "again", List.of()), now.plusSeconds(13))).isFalse();

        assertThat(queue.findSucceeded(product, JobType.GENERATE_DESCRIPTION, "h")).isPresent();
        assertThat(queue.find(importJob.id()).orElseThrow().error()).isEqualTo(new JobError("E", "m", List.of("d")));
        assertThat(queue.recent(10)).hasSize(2);

        Job stale = Job.queued(UUID.randomUUID(), JobType.EXTRACT_STRUCTURED_DATA, product, "s",
                new JobRequest.Extraction(List.of(new SourceBundle("s", null, List.of("t"), List.of(), List.of())),
                        null, ModelSelection.NONE), now);
        queue.enqueue(stale);
        queue.claimNext(now);
        assertThat(queue.requeueStale(now.plusSeconds(600))).isEqualTo(1);
        assertThat(queue.find(stale.id()).orElseThrow().status()).isEqualTo(JobStatus.QUEUED);
    }
}
