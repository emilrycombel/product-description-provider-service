package pl.descgen.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.in.JobExecution;
import pl.descgen.core.port.in.PromptAdministration;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.testing.CoreWorld;

class BootstrapUnitTest {

    private static PdsProperties properties(String key) {
        return new PdsProperties(key, Path.of("/tmp/pds-test"),
                new PdsProperties.Worker(1, Duration.ofMillis(10), 3, Duration.ofSeconds(1), Duration.ofMinutes(5)),
                new PdsProperties.Images(1_000, 1_000, Duration.ofSeconds(1), false, 6),
                new PdsProperties.Llm(Duration.ofSeconds(1), false),
                new PdsProperties.Suppliers(Map.of("a", 5)));
    }

    @Test
    void seedsOneDefaultPromptPerStageOnce() {
        CoreWorld world = new CoreWorld();
        DefaultPromptSeeder seeder = new DefaultPromptSeeder(world.promptAdmin);

        seeder.run(null);
        seeder.run(null);

        assertThat(world.promptAdmin.prompts()).hasSize(LlmStage.values().length);
        assertThat(world.promptResolver.resolve(LlmStage.DESCRIPTION, null).version().body())
                .contains("Allegro Product Description & GPSR Generator");
    }

    @Test
    void seederRestoresADefaultFlagInsteadOfDuplicating() {
        CoreWorld world = new CoreWorld();
        world.promptAdmin.create("default-polish", LlmStage.POLISH, false, "custom");

        new DefaultPromptSeeder(world.promptAdmin).run(null);

        assertThat(world.promptResolver.resolve(LlmStage.POLISH, null).version().body()).isEqualTo("custom");
    }

    @Test
    void seederRepairsADefaultThatLostItsVersion() {
        CoreWorld world = new CoreWorld();
        // what a crash between the two writes of PromptAdminService.create leaves behind
        world.prompts.save(new Prompt(UUID.randomUUID(), "default-description", LlmStage.DESCRIPTION, true));

        new DefaultPromptSeeder(world.promptAdmin).run(null);

        assertThat(world.promptAdmin.versions("default-description")).hasSize(1);
        assertThat(world.promptResolver.resolve(LlmStage.DESCRIPTION, null).version().body()).isNotBlank();
    }

    @Test
    void seederToleratesAnotherInstanceSeedingFirst() {
        CoreWorld world = new CoreWorld();
        // every create succeeds for the "other instance" and then reports the clash to this one
        PromptAdministration racing = (PromptAdministration) Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(), new Class<?>[] {PromptAdministration.class},
                (proxy, method, arguments) -> {
                    Object result = method.invoke(world.promptAdmin, arguments);
                    if ("create".equals(method.getName())) {
                        throw new ConflictException("PROMPT_EXISTS", "exists", null);
                    }
                    return result;
                });

        new DefaultPromptSeeder(racing).run(null);

        assertThat(world.promptAdmin.prompts()).hasSize(LlmStage.values().length);
    }

    @Test
    void encryptionKeyIsRequired() {
        PdsConfiguration configuration = new PdsConfiguration();

        assertThatThrownBy(() -> configuration.secretCipher(properties(""))).hasMessageContaining("encryption-key");
        assertThat(configuration.secretCipher(properties("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="))).isNotNull();
        assertThat(configuration.supplierDirectory(properties("x")).priorities().of("a")).isEqualTo(5);
    }

    @Test
    void workersRunJobsUntilStopped() throws InterruptedException {
        AtomicInteger runs = new AtomicInteger();
        JobExecution execution = new JobExecution() {
            @Override
            public boolean runNext() {
                if (runs.incrementAndGet() == 2) {
                    throw new IllegalStateException("one bad iteration must not kill the worker");
                }
                return runs.get() < 5;
            }

            @Override
            public int requeueStale(Duration olderThan) {
                return 1;
            }
        };
        JobWorkers workers = new JobWorkers(execution, properties("x"));

        workers.start();
        assertThat(workers.isRunning()).isTrue();
        for (int i = 0; i < 100 && runs.get() < 6; i++) {
            Thread.sleep(10);
        }
        workers.requeueStale();
        workers.stop();

        assertThat(runs.get()).isGreaterThanOrEqualTo(6);
        assertThat(workers.isRunning()).isFalse();
    }
}
