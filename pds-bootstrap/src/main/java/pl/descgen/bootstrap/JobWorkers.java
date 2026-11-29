package pl.descgen.bootstrap;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pl.descgen.core.port.in.JobExecution;

/**
 * Virtual-thread workers polling the job table. Each worker runs one job at a time; parallelism
 * towards a model server is further limited per endpoint inside the LLM adapter.
 */
@Component
public class JobWorkers implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(JobWorkers.class);

    private final JobExecution jobs;
    private final PdsProperties.Worker settings;
    private final List<Thread> threads = new CopyOnWriteArrayList<>();
    private final AtomicBoolean running = new AtomicBoolean();

    public JobWorkers(JobExecution jobs, PdsProperties properties) {
        this.jobs = jobs;
        this.settings = properties.worker();
    }

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        for (int i = 0; i < settings.threads(); i++) {
            threads.add(Thread.ofVirtual().name("pds-worker-" + i).start(this::loop));
        }
        LOG.info("started {} job workers", settings.threads());
    }

    // A worker must survive any failure of a single iteration; JobRunner already records job failures.
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    void loop() {
        while (running.get()) {
            boolean worked;
            try {
                worked = jobs.runNext();
            } catch (RuntimeException e) {
                LOG.error("job worker iteration failed", e);
                worked = false;
            }
            if (!worked && !pause()) {
                return;
            }
        }
    }

    private boolean pause() {
        try {
            Thread.sleep(settings.pollInterval());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
    public void requeueStale() {
        int requeued = jobs.requeueStale(settings.staleAfter());
        if (requeued > 0) {
            LOG.warn("requeued {} jobs whose worker stopped", requeued);
        }
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        threads.forEach(Thread::interrupt);
        threads.clear();
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }
}
