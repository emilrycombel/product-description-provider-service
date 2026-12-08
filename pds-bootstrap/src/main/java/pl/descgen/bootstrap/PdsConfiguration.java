package pl.descgen.bootstrap;

import java.time.Clock;
import java.util.List;
import org.jooq.DSLContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pl.descgen.categories.JsonCategoryDumpReader;
import pl.descgen.categories.JsonLlmConfigurationFormat;
import pl.descgen.categories.JsonPromptFileFormat;
import pl.descgen.categories.LocalFileStaging;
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
import pl.descgen.core.port.out.IdGenerator;
import pl.descgen.core.port.out.LlmGateway;
import pl.descgen.core.port.out.SupplierDirectory;
import pl.descgen.core.product.SupplierPriorities;
import pl.descgen.llm.LangChain4jGateway;
import pl.descgen.media.DifferenceHashFingerprinter;
import pl.descgen.media.SafeImageFetcher;
import pl.descgen.persistence.AesGcmSecretCipher;
import pl.descgen.persistence.JooqCatalogRepositories;
import pl.descgen.persistence.JooqDescriptionRepositories;
import pl.descgen.persistence.JooqJobQueue;
import pl.descgen.persistence.JooqLlmEndpointRepository;
import pl.descgen.persistence.JooqLlmModelRepository;
import pl.descgen.persistence.JooqOfferRepository;
import pl.descgen.persistence.JooqProductRepositories;
import pl.descgen.persistence.JooqStageDefaultRepository;

/**
 * Wires the framework-free core to its adapters. Every core class is a plain constructor call here,
 * which is the whole dependency graph in one place.
 */
@Configuration(proxyBeanMethods = false)
public class PdsConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    IdGenerator idGenerator() {
        return IdGenerator.random();
    }

    // ---- outbound adapters ----

    @Bean
    AesGcmSecretCipher secretCipher(PdsProperties properties) {
        if (properties.encryptionKey() == null || properties.encryptionKey().isBlank()) {
            throw new IllegalStateException("pds.encryption-key (PDS_ENCRYPTION_KEY) is required: "
                    + "32 random bytes, base64, e.g. `openssl rand -base64 32`");
        }
        return new AesGcmSecretCipher(properties.encryptionKey());
    }

    @Bean
    JooqProductRepositories productRepositories(DSLContext dsl) {
        return new JooqProductRepositories(dsl);
    }

    @Bean
    JooqDescriptionRepositories descriptionRepositories(DSLContext dsl) {
        return new JooqDescriptionRepositories(dsl);
    }

    @Bean
    JooqCatalogRepositories catalogRepositories(DSLContext dsl) {
        return new JooqCatalogRepositories(dsl);
    }

    @Bean
    JooqLlmEndpointRepository endpointRepository(DSLContext dsl, AesGcmSecretCipher cipher) {
        return new JooqLlmEndpointRepository(dsl, cipher);
    }

    @Bean
    JooqLlmModelRepository modelRepository(DSLContext dsl) {
        return new JooqLlmModelRepository(dsl);
    }

    @Bean
    JooqStageDefaultRepository stageDefaultRepository(DSLContext dsl) {
        return new JooqStageDefaultRepository(dsl);
    }

    @Bean
    JooqOfferRepository offerRepository(DSLContext dsl) {
        return new JooqOfferRepository(dsl);
    }

    @Bean
    JooqJobQueue jobQueue(DSLContext dsl) {
        return new JooqJobQueue(dsl);
    }

    @Bean
    LlmGateway llmGateway(Clock clock, PdsProperties properties) {
        return new LangChain4jGateway(clock, properties.llm().permitWait());
    }

    @Bean
    SafeImageFetcher imageFetcher(PdsProperties properties) {
        PdsProperties.Images images = properties.images();
        return new SafeImageFetcher(new SafeImageFetcher.Settings(images.maxBytes(), images.timeout(),
                images.allowPrivateNetworks()));
    }

    @Bean
    DifferenceHashFingerprinter imageFingerprinter(PdsProperties properties) {
        return new DifferenceHashFingerprinter(properties.images().maxPixels());
    }

    @Bean
    JsonCategoryDumpReader categoryDumpReader() {
        return new JsonCategoryDumpReader();
    }

    @Bean
    LocalFileStaging fileStaging(PdsProperties properties) {
        return new LocalFileStaging(properties.stagingDir());
    }

    @Bean
    SupplierDirectory supplierDirectory(PdsProperties properties) {
        SupplierPriorities priorities = new SupplierPriorities(properties.suppliers().priorities());
        return () -> priorities;
    }

    // ---- core ----

    @Bean
    ModelResolver modelResolver(JooqLlmModelRepository models, JooqLlmEndpointRepository endpoints,
            JooqStageDefaultRepository defaults, PdsProperties properties) {
        return new ModelResolver(models, endpoints, defaults, properties.llm().allowApiKeysOverHttp());
    }

    @Bean
    PromptResolver promptResolver(JooqCatalogRepositories catalog) {
        return new PromptResolver(catalog, catalog);
    }

    @Bean
    VariantKeyResolver variantKeyResolver(JooqCatalogRepositories catalog) {
        return new VariantKeyResolver(catalog);
    }

    @Bean
    CategoryAssigner categoryAssigner(JooqCatalogRepositories catalog, LlmGateway llm) {
        return new CategoryAssigner(catalog, catalog, llm);
    }

    @Bean
    JobSubmitter jobSubmitter(JooqJobQueue queue, IdGenerator ids, Clock clock) {
        return new JobSubmitter(queue, ids, clock);
    }

    @Bean
    @SuppressWarnings("PMD.ExcessiveParameterList") // the handler's collaborators, injected by Spring
    ExtractionJobHandler extractionJobHandler(JooqProductRepositories products, SafeImageFetcher fetcher,
            DifferenceHashFingerprinter fingerprinter, LlmGateway llm, ModelResolver models, PromptResolver prompts,
            CategoryAssigner assigner, SupplierDirectory suppliers, IdGenerator ids, Clock clock,
            PdsProperties properties) {
        return new ExtractionJobHandler(products, products, products, products, fetcher, fingerprinter, llm, models,
                prompts, assigner, suppliers, ids, clock, properties.images().dedupeDistance());
    }

    @Bean
    DescriptionJobHandler descriptionJobHandler(JooqProductRepositories products,
            JooqDescriptionRepositories descriptions, LlmGateway llm, ModelResolver models, PromptResolver prompts,
            VariantKeyResolver variantKeys, IdGenerator ids, Clock clock) {
        return new DescriptionJobHandler(products, descriptions, descriptions, products, llm, models, prompts,
                variantKeys, ids, clock);
    }

    @Bean
    CategoryImportJobHandler categoryImportJobHandler(LocalFileStaging staging, JsonCategoryDumpReader reader,
            JooqCatalogRepositories catalog, Clock clock) {
        return new CategoryImportJobHandler(staging, reader, catalog, clock);
    }

    @Bean
    OfferAuditJobHandler offerAuditJobHandler(JooqOfferRepository offers, JooqProductRepositories products,
            SafeImageFetcher fetcher, LlmGateway llm, ModelResolver models, PromptResolver prompts,
            JobSubmitter submitter, Clock clock) {
        return new OfferAuditJobHandler(offers, products, fetcher, llm, models, prompts, submitter, clock);
    }

    @Bean
    OfferOptimizationJobHandler offerOptimizationJobHandler(JooqOfferRepository offers,
            JooqProductRepositories products, SafeImageFetcher fetcher, LlmGateway llm, ModelResolver models,
            PromptResolver prompts, Clock clock) {
        return new OfferOptimizationJobHandler(offers, products, fetcher, llm, models, prompts, clock);
    }

    @Bean
    @SuppressWarnings("PMD.ExcessiveParameterList") // one handler per job type, injected by Spring
    JobRunner jobRunner(JooqJobQueue queue, ExtractionJobHandler extraction, DescriptionJobHandler description,
            CategoryImportJobHandler categoryImport, OfferAuditJobHandler offerAudit,
            OfferOptimizationJobHandler offerOptimization, Clock clock, PdsProperties properties) {
        return new JobRunner(queue, List.of(extraction, description, categoryImport, offerAudit, offerOptimization),
                clock, properties.worker().maxAttempts(), properties.worker().baseBackoff());
    }

    @Bean
    OfferService offerService(JooqOfferRepository offers, JooqProductRepositories products,
            SafeImageFetcher fetcher, JooqJobQueue queue, JobSubmitter submitter, IdGenerator ids, Clock clock) {
        return new OfferService(offers, products, fetcher, queue, submitter, ids, clock);
    }

    @Bean
    StructuredDataService structuredDataService(JooqProductRepositories products, CategoryAssigner assigner,
            JobSubmitter submitter, IdGenerator ids, Clock clock) {
        return new StructuredDataService(products, products, assigner, submitter, ids, clock);
    }

    @Bean
    DescriptionService descriptionService(JooqDescriptionRepositories descriptions, JooqProductRepositories products,
            JobSubmitter submitter) {
        return new DescriptionService(descriptions, products, products, submitter);
    }

    @Bean
    LlmAdminService llmAdminService(JooqLlmEndpointRepository endpoints, JooqLlmModelRepository models,
            JooqStageDefaultRepository defaults, LlmGateway llm, PdsProperties properties) {
        return new LlmAdminService(endpoints, models, defaults, llm, new JsonLlmConfigurationFormat(),
                properties.llm().allowApiKeysOverHttp());
    }

    @Bean
    PromptAdminService promptAdminService(JooqCatalogRepositories catalog, PromptResolver resolver, IdGenerator ids,
            Clock clock) {
        return new PromptAdminService(catalog, catalog, resolver, ids, clock, new JsonPromptFileFormat());
    }

    @Bean
    CategoryAdminService categoryAdminService(JooqCatalogRepositories catalog, LocalFileStaging staging,
            JobSubmitter submitter, VariantKeyResolver variantKeys, Clock clock) {
        return new CategoryAdminService(catalog, staging, submitter, variantKeys, clock);
    }

    @Bean
    TemplateAdminService templateAdminService(JooqDescriptionRepositories descriptions) {
        return new TemplateAdminService(descriptions);
    }

    @Bean
    JobQueryService jobQueryService(JooqJobQueue queue) {
        return new JobQueryService(queue);
    }
}
