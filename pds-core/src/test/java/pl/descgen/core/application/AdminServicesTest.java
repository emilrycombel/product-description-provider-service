package pl.descgen.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelConfigurationException;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.product.ExtractedFact;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.prompt.EffectivePrompt;
import pl.descgen.core.port.in.CategoryAdministration;
import pl.descgen.core.testing.CoreWorld;

class AdminServicesTest {

    private final CoreWorld world = new CoreWorld().configured();

    private static LlmEndpoint openAi(ApiKey key) {
        return new LlmEndpoint("openai", key == null ? LlmProvider.OPENAI_COMPATIBLE : LlmProvider.OPENAI,
                URI.create("https://api.openai.com/v1"), key, Map.of(), Duration.ofSeconds(30), 4, 0);
    }

    @Test
    void endpointsKeepKeysAndRefuseDeletesInUse() {
        LlmEndpoint created = world.llmAdmin.saveEndpoint(openAi(new ApiKey("sk-1")));
        LlmEndpoint updated = world.llmAdmin.saveEndpoint(openAi(null));

        assertThat(created.version()).isEqualTo(1);
        assertThat(updated.version()).isEqualTo(2);
        assertThat(updated.apiKey()).isEqualTo(new ApiKey("sk-1"));
        assertThat(world.llmAdmin.endpoints()).hasSize(2);
        assertThat(world.llmAdmin.remoteModels("openai")).containsExactly("model-a", "model-b");
        assertThatThrownBy(() -> world.llmAdmin.deleteEndpoint("lmstudio"))
                .isInstanceOf(ConflictException.class).hasMessageContaining("used by models");
        world.llmAdmin.deleteEndpoint("openai");
        assertThatThrownBy(() -> world.llmAdmin.endpoint("openai")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void modelsAndDefaults() {
        LlmModel saved = world.llmAdmin.saveModel(new LlmModel("extra", "lmstudio", "x", ModelParameters.DEFAULT,
                Set.of(), 0));

        assertThat(saved.version()).isEqualTo(1);
        assertThat(world.llmAdmin.saveModel(saved).version()).isEqualTo(2);
        assertThat(world.llmAdmin.models()).extracting(LlmModel::name).contains("extra");
        assertThat(world.llmAdmin.probe("extra").ok()).isTrue();
        assertThatThrownBy(() -> world.llmAdmin.saveModel(new LlmModel("m", "nowhere", "x", ModelParameters.DEFAULT,
                Set.of(), 0))).hasMessageContaining("does not exist");
        assertThatThrownBy(() -> world.llmAdmin.setStageDefault(LlmStage.VISION, "extra"))
                .hasMessageContaining("lacks");
        assertThatThrownBy(() -> world.llmAdmin.setStageDefault(LlmStage.VISION, "nope"))
                .hasMessageContaining("does not exist");
        world.llmAdmin.setStageDefault(LlmStage.CATEGORY, "extra");
        assertThat(world.llmAdmin.stageDefaults()).containsEntry(LlmStage.CATEGORY, "extra");
        assertThatThrownBy(() -> world.llmAdmin.deleteModel("extra")).isInstanceOf(ConflictException.class);
        world.llmAdmin.clearStageDefault(LlmStage.CATEGORY);
        world.llmAdmin.deleteModel("extra");
        assertThatThrownBy(() -> world.llmAdmin.model("extra")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void modelResolutionOrder() {
        ModelResolver resolver = world.modelResolver;

        assertThat(resolver.resolve(LlmStage.CATEGORY, ModelSelection.NONE).model().name()).isEqualTo("vision");
        assertThat(resolver.resolve(LlmStage.DESCRIPTION, ModelSelection.of(LlmStage.DESCRIPTION, "polisher"))
                .model().name()).isEqualTo("polisher");
        assertThatThrownBy(() -> resolver.resolve(LlmStage.VISION, ModelSelection.of(LlmStage.VISION, "writer")))
                .isInstanceOfSatisfying(ModelConfigurationException.class,
                        e -> assertThat(e.code()).isEqualTo("MISSING_CAPABILITY"));
        assertThatThrownBy(() -> resolver.resolve(LlmStage.POLISH, ModelSelection.of(LlmStage.POLISH, "nope")))
                .hasMessageContaining("does not exist");
        world.models.save(new LlmModel("orphan", "gone", "x", ModelParameters.DEFAULT, Set.of(Capability.VISION), 1));
        assertThatThrownBy(() -> resolver.resolve(LlmStage.VISION, ModelSelection.of(LlmStage.VISION, "orphan")))
                .hasMessageContaining("endpoint 'gone'");
        world.defaults.byStage.clear();
        assertThatThrownBy(() -> resolver.resolve(LlmStage.VISION, ModelSelection.NONE))
                .hasMessageContaining("no model");
    }

    @Test
    void promptsVersionsAndInheritance() {
        world.promptAdmin.create("phones", LlmStage.DESCRIPTION, false, "Phones v1");
        assertThat(world.promptAdmin.addVersion("phones", "Phones v2").version()).isEqualTo(2);
        world.promptAdmin.assign(CoreWorld.PHONES, "phones");

        EffectivePrompt effective = world.promptAdmin.effective(CoreWorld.GLASS);

        assertThat(effective.version().body()).isEqualTo("Phones v2");
        assertThat(effective.inheritedFrom()).isEqualTo(CoreWorld.PHONES);
        assertThat(effective.walked()).containsExactly(CoreWorld.GLASS, CoreWorld.PHONES);
        assertThat(effective.isDefault()).isFalse();
        assertThat(world.promptAdmin.versions("phones")).hasSize(2);
        assertThat(world.promptAdmin.version("phones", 1).body()).isEqualTo("Phones v1");
        assertThatThrownBy(() -> world.promptAdmin.version("phones", 7)).isInstanceOf(NotFoundException.class);

        world.promptAdmin.unassign(CoreWorld.PHONES);
        assertThat(world.promptAdmin.effective(CoreWorld.GLASS).isDefault()).isTrue();
        assertThatThrownBy(() -> world.promptAdmin.create("phones", LlmStage.DESCRIPTION, false, "x"))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> world.promptAdmin.assign(CoreWorld.GLASS, "default-polish"))
                .hasMessageContaining("only DESCRIPTION prompts");
        assertThatThrownBy(() -> world.promptAdmin.assign(CategoryId.of("404"), "phones"))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> world.promptAdmin.effective(CategoryId.of("404")))
                .isInstanceOf(NotFoundException.class);

        world.promptAdmin.makeDefault("phones");
        assertThat(world.prompts.findDefault(LlmStage.DESCRIPTION).orElseThrow().name()).isEqualTo("phones");
        assertThat(world.promptAdmin.prompts()).hasSize(LlmStage.values().length + 1);
    }

    @Test
    void missingDefaultPromptIsReported() {
        CoreWorld bare = new CoreWorld();

        assertThatThrownBy(() -> bare.promptResolver.resolve(LlmStage.POLISH, null))
                .isInstanceOf(NotFoundException.class).hasMessageContaining("POLISH");
    }

    @Test
    void variantKeysInheritAndValidate() {
        world.categoryAdmin.setVariantKeys(CoreWorld.PHONES, Set.of("compatibleModels", " color "));

        CategoryAdministration.VariantKeysView view = world.categoryAdmin.variantKeys(CoreWorld.GLASS);

        assertThat(view.own()).isEmpty();
        assertThat(view.effective()).containsExactlyInAnyOrder("compatibleModels", "color");
        assertThat(world.categoryAdmin.category(CoreWorld.GLASS).leaf()).isTrue();
        assertThatThrownBy(() -> world.categoryAdmin.setVariantKeys(CoreWorld.GLASS, Set.of("bad key")))
                .hasMessageContaining("camelCase");
        assertThatThrownBy(() -> world.categoryAdmin.setVariantKeys(CoreWorld.GLASS, Set.of(" ")))
                .hasMessageContaining("at least one");
        world.categoryAdmin.clearVariantKeys(CoreWorld.PHONES);
        assertThat(world.categoryAdmin.variantKeys(CoreWorld.GLASS).effective())
                .isEqualTo(pl.descgen.core.template.VariantKeys.DEFAULTS);
        assertThat(world.variantKeyResolver.resolve(null)).isEqualTo(pl.descgen.core.template.VariantKeys.DEFAULTS);
    }

    @Test
    void templatesAdmin() {
        assertThatThrownBy(() -> world.templateAdmin.templates(0, 0)).hasMessageContaining("limit");
        assertThatThrownBy(() -> world.templateAdmin.template(UUID.randomUUID()))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void structuredDataEditsCreateVersions() {
        ExternalId id = ExternalId.of("P");
        world.storeData("P", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16", "czarny", "5901234123457"));

        StructuredData patched = world.structuredService.patchFacts(id, Map.of(
                "color", Optional.of(List.of(" biały ")), "series", Optional.empty(),
                "compatibleModels", Optional.of(List.of("iPhone 16", "iPhone 16 Plus"))));
        StructuredData recategorised = world.structuredService.setCategory(id, CoreWorld.CASES);

        assertThat(patched.version()).isEqualTo(2);
        assertThat(patched.firstValue("color")).contains("biały");
        assertThat(patched.fact("series")).isEmpty();
        assertThat(recategorised.version()).isEqualTo(3);
        assertThat(recategorised.categoryId()).isEqualTo(CoreWorld.CASES);
        assertThat(world.memory.remembered).containsValue(CoreWorld.CASES);
        assertThat(world.structuredService.version(id, 1).version()).isEqualTo(1);
        assertThatThrownBy(() -> world.structuredService.version(id, 9)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> world.structuredService.patchFacts(id, Map.of()))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> world.structuredService.patchFacts(id, Map.of(" ", Optional.of(List.of("x")))))
                .hasMessageContaining("blank");
        assertThatThrownBy(() -> world.structuredService.patchFacts(id, Map.of("color", Optional.of(List.of(" ")))))
                .hasMessageContaining("at least one value");
        assertThatThrownBy(() -> world.structuredService.patchFacts(id,
                Map.of("color", Optional.of(List.of("a", "b"))))).hasMessageContaining("single value");
        assertThatThrownBy(() -> world.structuredService.patchFacts(id,
                Map.of("color", Optional.of(List.of("x".repeat(2_001)))))).hasMessageContaining("limited");
        assertThatThrownBy(() -> world.structuredService.setCategory(id, CoreWorld.PHONES))
                .hasMessageContaining("not an active leaf");
        assertThatThrownBy(() -> world.structuredService.setCategory(id, CategoryId.of("404")))
                .hasMessageContaining("unknown category");
    }

    @Test
    void galleryUrlsMustBeHttpsAndReferToKnownImages() {
        ExternalId id = ExternalId.of("P");
        StructuredData base = world.storeData("P", CoreWorld.GLASS, Map.of());
        world.structured.all.clear();
        world.structured.save(new StructuredData(base.id(), id, 1, base.sourceBundleId(), base.categoryId(),
                List.of(), List.of(), List.of(new pl.descgen.core.product.ProductImage("img-1", "h", 0, 1, 1,
                        List.of(), "image/jpeg", null)), List.of(), Map.of(), base.createdAt()));

        world.structuredService.setGalleryUrl(id, "img-1", "https://a.allegroimg.com/x.jpg");

        assertThat(world.structuredService.galleryUrls(id)).containsEntry("img-1", "https://a.allegroimg.com/x.jpg");
        assertThatThrownBy(() -> world.structuredService.setGalleryUrl(id, "img-2", "https://x/y"))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> world.structuredService.setGalleryUrl(id, "img-1", "http://x/y"))
                .hasMessageContaining("https");
        assertThatThrownBy(() -> world.structuredService.setGalleryUrl(id, "img-1", "https://bad host/"))
                .hasMessageContaining("not a valid URL");
        assertThatThrownBy(() -> world.structuredService.latest(ExternalId.of("NONE")))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void extractionSubmissionValidatesTheCallersCategory() {
        assertThatThrownBy(() -> world.structuredService.submitExtraction(ExternalId.of("P"),
                new pl.descgen.core.job.JobRequest.Extraction(List.of(new pl.descgen.core.product.SourceBundle("s",
                        null, List.of("t"), List.of(), List.of())), CoreWorld.PHONES, ModelSelection.NONE)))
                .hasMessageContaining("not an active leaf");
        assertThat(ExtractedFact.class).isNotNull();
    }

    @Test
    void modelUpdatesCannotBreakTheStagesTheyServe() {
        world.llmAdmin.setStageDefault(LlmStage.VISION, "vision");
        LlmModel withoutVision = new LlmModel("vision", "lmstudio", "qwen2.5-vl-7b-instruct",
                ModelParameters.DEFAULT, Set.of(Capability.JSON_SCHEMA), 0);

        assertThatThrownBy(() -> world.llmAdmin.saveModel(withoutVision))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("default for [VISION]");
        assertThat(world.llmAdmin.model("vision").capabilities()).contains(Capability.VISION);
        assertThat(world.llmAdmin.saveModel(new LlmModel("vision", "lmstudio", "qwen3-vl", ModelParameters.DEFAULT,
                Set.of(Capability.VISION), 0)).version()).isEqualTo(2);
    }

    @Test
    void apiKeysAreNotSentOverPlainHttpToOtherHosts() {
        LlmEndpoint remoteHttp = new LlmEndpoint("litellm", LlmProvider.LITELLM,
                URI.create("http://litellm.internal:4000/v1"), new ApiKey("sk-1"), Map.of(), Duration.ofSeconds(30),
                1, 0);
        LlmEndpoint local = new LlmEndpoint("local", LlmProvider.LITELLM, URI.create("http://127.0.0.1:4000/v1"),
                new ApiKey("sk-1"), Map.of(), Duration.ofSeconds(30), 1, 0);

        assertThatThrownBy(() -> world.llmAdmin.saveEndpoint(remoteHttp))
                .isInstanceOfSatisfying(InvalidInputException.class,
                        e -> assertThat(e.code()).isEqualTo("API_KEY_OVER_HTTP"));
        assertThat(world.llmAdmin.saveEndpoint(local).apiKey()).isNotNull();
        // an explicit opt-in for a trusted network
        LlmAdminService trusting = new LlmAdminService(world.endpoints, world.models, world.defaults, world.llm,
                world.llmConfigFiles, true);
        assertThat(trusting.saveEndpoint(remoteHttp).version()).isEqualTo(1);
        // the stored key is checked too: switching an https endpoint to plain http is refused
        world.llmAdmin.saveEndpoint(openAi(new ApiKey("sk-2")));
        LlmEndpoint downgraded = new LlmEndpoint("openai", LlmProvider.OPENAI_COMPATIBLE,
                URI.create("http://api.openai.com/v1"), null, Map.of(), Duration.ofSeconds(30), 4, 0);
        assertThatThrownBy(() -> world.llmAdmin.saveEndpoint(downgraded)).hasMessageContaining("unencrypted");
    }

    @Test
    void endpointsStoredBeforeTheRuleCannotSendKeysOverHttp() {
        // stored directly, as an endpoint saved earlier or while the opt-in was on would be
        world.endpoints.save(new LlmEndpoint("lmstudio", LlmProvider.LM_STUDIO,
                URI.create("http://gpu-box.internal:1234/v1"), new ApiKey("sk-1"), Map.of(), Duration.ofSeconds(60),
                2, 2));

        assertThatThrownBy(() -> world.modelResolver.resolve(LlmStage.DESCRIPTION, ModelSelection.NONE))
                .isInstanceOfSatisfying(ModelConfigurationException.class,
                        e -> assertThat(e.code()).isEqualTo("API_KEY_OVER_HTTP"));
        assertThatThrownBy(() -> world.llmAdmin.remoteModels("lmstudio")).hasMessageContaining("unencrypted");
        assertThatThrownBy(() -> world.llmAdmin.probe("writer")).hasMessageContaining("unencrypted");
        assertThat(new ModelResolver(world.models, world.endpoints, world.defaults, true)
                .resolve(LlmStage.DESCRIPTION, ModelSelection.NONE).endpoint().name()).isEqualTo("lmstudio");
    }
}
