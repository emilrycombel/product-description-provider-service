package pl.descgen.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.in.JobExecution;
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
