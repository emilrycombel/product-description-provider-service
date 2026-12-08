package pl.descgen.core.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.DomainException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.common.RawJson;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobError;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.job.JobType;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.offer.OfferPromptInput;
import pl.descgen.core.offer.OfferStatus;
import pl.descgen.core.offer.OfferSubmission;
import pl.descgen.core.offer.OfferSubmissionResult;
import pl.descgen.core.offer.OfferVersion;
import pl.descgen.core.offer.OfferView;
import pl.descgen.core.product.SourceImage;
import pl.descgen.core.testing.CoreWorld;

class OfferAnalysisTest {

    private static final ExternalId OFFER = ExternalId.of("17283946501");
    private static final RawJson DESCRIPTION = new RawJson("{\"sections\":[{\"items\":[{\"content\":"
            + "\"<p>Szkło</p>\",\"type\":\"TEXT\"}]}]}");
    private static final String MAIN = "https://a.allegroimg.com/original/main.jpg";

    private CoreWorld world;

    @BeforeEach
    void setUp() {
        world = new CoreWorld().configured();
    }

    private static OfferSubmission offer(String title, List<SourceImage> images, ModelSelection models,
            boolean force) {
        return new OfferSubmission(OFFER, title, DESCRIPTION, images, "10532", null, null, null, null, null, models,
                force);
    }

    private static OfferSubmission offer(String title) {
        return offer(title, List.of(SourceImage.ofUrl(URI.create(MAIN))), ModelSelection.NONE, false);
    }

    private OfferView runAll() {
        while (world.runner.runNext()) {
            // drain the queue
        }
        return world.offerService.latest(OFFER);
    }

    @Test
    void auditsThenOptimisesAndRecordsWhatProducedThem() {
        OfferSubmissionResult submitted = world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));

        assertThat(submitted.version()).isEqualTo(1);
        assertThat(submitted.unchanged()).isFalse();
        assertThat(submitted.status()).isEqualTo(OfferStatus.QUEUED);
        assertThat(world.offerService.latest(OFFER).status()).isEqualTo(OfferStatus.QUEUED);
        world.runner.runNext();
        OfferView audited = world.offerService.latest(OFFER);
        assertThat(audited.status()).isEqualTo(OfferStatus.OPTIMIZING);
        assertThat(audited.version().audit()).isNotNull();
        OfferView done = runAll();

        assertThat(done.status()).isEqualTo(OfferStatus.DONE);
        OfferVersion v = done.version();
        // no OFFER_* defaults: both stages fall back to the DESCRIPTION default
        assertThat(world.llm.calls).containsSubsequence("offer-audit:writer", "offer-optimization:writer");
        assertThat(v.audit().model()).isEqualTo("writer");
        assertThat(v.audit().prompt()).isEqualTo("default-offer_audit@1");
        assertThat(v.audit().answer().qualityScore()).isEqualTo(74);
        assertThat(v.audit().checks()).isEmpty();
        assertThat(v.optimization().prompt()).isEqualTo("default-offer_optimization@1");
        assertThat(v.optimization().checks()).isEmpty();
        assertThat(world.queue.find(v.auditJobId()).orElseThrow().resultRef())
                .isEqualTo("/api/v1/offers/17283946501/versions/1");
        // writer has no VISION: images are described, not attached
        OfferPromptInput.Image image = world.llm.offerInputs.getFirst().images().getFirst();
        assertThat(image.pixels()).isNull();
        assertThat(image.unavailableReason()).isEqualTo(OfferInputs.NO_VISION);
        assertThat(image.reference()).isEqualTo(MAIN);
    }

    @Test
    void anUnchangedOfferStartsNothingUnlessForced() {
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        OfferSubmissionResult whileRunning = world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        assertThat(whileRunning.unchanged()).isTrue();
        assertThat(whileRunning.jobId()).isNotNull();
        runAll();
        int jobs = world.queue.jobs.size();

        OfferSubmissionResult again = world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));

        assertThat(again.unchanged()).isTrue();
        assertThat(again.version()).isEqualTo(1);
        assertThat(again.jobId()).isNull();
        assertThat(again.status()).isEqualTo(OfferStatus.DONE);
        assertThat(world.queue.jobs).hasSize(jobs);

        OfferSubmissionResult forced = world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro",
                List.of(SourceImage.ofUrl(URI.create(MAIN))), ModelSelection.of(LlmStage.OFFER_AUDIT, "vision"), true));
        assertThat(forced.unchanged()).isFalse();
        assertThat(forced.version()).isEqualTo(2);
        OfferView second = runAll();
        assertThat(second.version().forced()).isTrue();
        assertThat(second.version().contentHash()).isEqualTo(world.offerService.version(OFFER, 1).version()
                .contentHash());
        assertThat(second.version().audit().model()).isEqualTo("vision");

        OfferSubmissionResult changed = world.offerService.submit(offer("Szkło hartowane Spigen do iPhone 16 Pro"));
        assertThat(changed.version()).isEqualTo(3);
        assertThat(runAll().version().forced()).isFalse();
        assertThat(world.offerService.versions(OFFER)).extracting(view -> view.version().version())
                .containsExactly(3, 2, 1);
        assertThat(world.offerService.offers(10)).hasSize(1);
    }

    @Test
    void refusesANewAnalysisWhileOneRunsAndRetriesAFailedOneWithoutForce() {
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));

        assertThatThrownBy(() -> world.offerService.submit(offer("Inny tytuł szkła hartowanego")))
                .isInstanceOfSatisfying(ConflictException.class,
                        e -> assertThat(e.code()).isEqualTo("OFFER_ANALYSIS_RUNNING"));
        assertThatThrownBy(() -> world.offerService.reanalyse(OFFER, ModelSelection.NONE))
                .isInstanceOf(ConflictException.class);

        world.llm.failNextOfferCall = new InvalidInputException("MODEL_CALL_FAILED", "refused");
        OfferView failed = runAll();
        assertThat(failed.status()).isEqualTo(OfferStatus.FAILED);
        assertThat(failed.error().code()).isEqualTo("MODEL_CALL_FAILED");

        OfferSubmissionResult retried = world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        assertThat(retried.unchanged()).isFalse();
        assertThat(retried.version()).isEqualTo(2);
        assertThat(runAll().status()).isEqualTo(OfferStatus.DONE);
    }

    @Test
    void aFailedOptimizationLeavesTheAuditAndARetryWaitsAsQueued() {
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        world.runner.runNext();
        world.llm.failNextOfferCall = new TransientFailureException("busy");
        world.runner.runNext();

        OfferView retrying = world.offerService.latest(OFFER);
        assertThat(retrying.status()).isEqualTo(OfferStatus.OPTIMIZING);
        assertThat(retrying.error().code()).isEqualTo("TRANSIENT_FAILURE");
        world.clock.advance(Duration.ofMinutes(5));
        assertThat(runAll().status()).isEqualTo(OfferStatus.DONE);
    }

    @Test
    void visionModelsSeeFetchedAndInlineImagesAndUnloadableOnesAreDescribed() {
        world.fetcher.with(MAIN, "main-bytes");
        String inline = Base64.getEncoder().encodeToString("inline-bytes".getBytes(StandardCharsets.UTF_8));
        List<SourceImage> images = List.of(SourceImage.ofUrl(URI.create(MAIN)),
                SourceImage.ofUrl(URI.create("https://blocked.example/x.jpg")),
                new SourceImage(null, inline, "image/png", null));

        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro", images,
                ModelSelection.of(LlmStage.OFFER_AUDIT, "vision"), false));
        runAll();

        List<OfferPromptInput.Image> seen = world.llm.offerInputs.getFirst().images();
        assertThat(new String(seen.get(0).pixels().bytes(), StandardCharsets.UTF_8)).isEqualTo("main-bytes");
        assertThat(seen.get(1).pixels()).isNull();
        assertThat(seen.get(1).unavailableReason()).contains("blocked");
        assertThat(seen.get(2).pixels().mediaType()).isEqualTo("image/png");
        assertThat(seen.get(2).reference()).startsWith("sha256:");
        // the optimization model (no override, so writer) gets no pixels
        assertThat(world.llm.offerInputs.get(1).images()).allMatch(i -> i.pixels() == null);

        assertThat(new String(world.offerService.image(OFFER, 1, 2).bytes(), StandardCharsets.UTF_8))
                .isEqualTo("inline-bytes");
        assertThatThrownBy(() -> world.offerService.image(OFFER, 1, 0)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> world.offerService.image(OFFER, 1, 9)).isInstanceOf(NotFoundException.class);
        world.offers.images.clear();
        assertThatThrownBy(() -> world.offerService.image(OFFER, 1, 2)).isInstanceOf(NotFoundException.class);

        world.offerService.reanalyse(OFFER, ModelSelection.of(LlmStage.OFFER_AUDIT, "vision"));
        runAll();
        assertThat(world.llm.offerInputs.get(2).images().get(2).unavailableReason()).contains("no longer stored");
    }

    @Test
    void aLinkedProductSendsItsFactsAndItsNewDataCountsAsAChange() {
        world.storeData("SKU-1", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16 Pro", "przezroczysty", "590"));
        OfferSubmission linked = new OfferSubmission(OFFER, "Szkło hartowane do iPhone 16 Pro", DESCRIPTION, List.of(),
                null, new RawJson("{\"a\":1}"), new RawJson("[]"), new RawJson("{}"), new RawJson("{}"),
                ExternalId.of("SKU-1"), ModelSelection.NONE, false);

        world.offerService.submit(linked);
        runAll();
        assertThat(world.llm.offerInputs.getFirst().productFacts()).extracting(f -> f.key()).contains("ean");
        assertThat(world.offerService.latest(OFFER).version().content().productDataVersion()).isEqualTo(1);

        world.storeData("SKU-1", CoreWorld.GLASS, CoreWorld.glassFacts("iPhone 16 Pro", "czarny", "590"));
        assertThat(world.offerService.submit(linked).unchanged()).isFalse();
        world.structured.all.clear();
        runAll();
        assertThat(world.llm.offerInputs.getLast().productFacts()).isEmpty();

        assertThatThrownBy(() -> world.offerService.submit(new OfferSubmission(OFFER, "Szkło hartowane do iPhone",
                DESCRIPTION, List.of(), null, null, null, null, null, ExternalId.of("NOPE"), ModelSelection.NONE,
                false))).isInstanceOf(NotFoundException.class);
    }

    @Test
    void refusesInvalidOffers() {
        List<SourceImage> tooMany = new ArrayList<>();
        for (int i = 0; i < 17; i++) {
            tooMany.add(SourceImage.ofUrl(URI.create("https://a.example/" + i + ".jpg")));
        }
        String png = Base64.getEncoder().encodeToString(new byte[] {1, 2});
        for (OfferSubmission bad : List.of(offer("  "), offer("x".repeat(501)),
                offer("Szkło", tooMany, ModelSelection.NONE, false),
                offer("Szkło", List.of(SourceImage.ofUrl(URI.create("ftp://a.example/x.jpg"))), ModelSelection.NONE,
                        false),
                offer("Szkło", List.of(SourceImage.ofUrl(URI.create("relative.jpg"))), ModelSelection.NONE, false),
                offer("Szkło", List.of(new SourceImage(null, png, "image/svg+xml", null)), ModelSelection.NONE,
                        false),
                new OfferSubmission(OFFER, "Szkło", new RawJson("{\"sections\":[],\"x\":\"" + "y".repeat(500_000)
                        + "\"}"), List.of(), null, null, null, null, null, null, ModelSelection.NONE, false))) {
            assertThatThrownBy(() -> world.offerService.submit(bad)).isInstanceOf(InvalidInputException.class);
        }
        assertThat(world.offers.byKey).isEmpty();
        assertThatThrownBy(() -> world.offerService.latest(OFFER)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> world.offerService.versions(OFFER)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> world.offerService.version(OFFER, 1)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> world.offerService.reanalyse(OFFER, ModelSelection.NONE))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void statusFollowsTheJobsEvenWhenOneIsMissing() {
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        OfferVersion v = world.offers.findLatest(OFFER).orElseThrow();
        world.queue.jobs.clear();
        assertThat(world.offerService.latest(OFFER).status()).isEqualTo(OfferStatus.FAILED);
        assertThat(world.offerService.latest(OFFER).error()).isEqualTo(OfferService.NO_JOB);

        world.offers.byKey.put(OFFER.value() + "#1", new OfferVersion(v.id(), OFFER, 1, v.contentHash(),
                v.content(), v.models(), false, v.createdAt(), null, null, null, null));
        assertThat(world.offerService.latest(OFFER).status()).isEqualTo(OfferStatus.FAILED);
        // a failed version is replaced by sending it again
        assertThat(world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro")).version()).isEqualTo(2);
    }

    @Test
    void handlersResumeAfterACrashAndRefuseWhatTheyCannotDo() {
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        runAll();
        OfferVersion done = world.offers.findLatest(OFFER).orElseThrow();
        // audit stored, but the crash came before the optimization job was attached
        world.offers.byKey.put(OFFER.value() + "#1", new OfferVersion(done.id(), OFFER, 1, done.contentHash(),
                done.content(), done.models(), false, done.createdAt(), done.auditJobId(), null, done.audit(), null));
        int calls = world.llm.calls.size();
        world.offerAudit.handle(claim(JobType.AUDIT_OFFER, new JobRequest.AuditOffer(1)));
        assertThat(world.llm.calls).hasSize(calls);
        assertThat(world.offers.findLatest(OFFER).orElseThrow().optimizationJobId()).isNotNull();

        Job optimization = claim(JobType.OPTIMIZE_OFFER, new JobRequest.OptimizeOffer(1));
        world.offers.byKey.put(OFFER.value() + "#1", new OfferVersion(done.id(), OFFER, 1, done.contentHash(),
                done.content(), done.models(), false, done.createdAt(), done.auditJobId(), optimization.id(), null,
                null));
        assertThatThrownBy(() -> world.offerOptimization.handle(optimization)).isInstanceOfSatisfying(
                DomainException.class, e -> assertThat(e.code()).isEqualTo("OFFER_NOT_AUDITED"));
        // a job that is not the version's optimization does no work
        assertThatThrownBy(() -> world.offerOptimization.handle(claim(JobType.OPTIMIZE_OFFER,
                new JobRequest.OptimizeOffer(1)))).isInstanceOfSatisfying(DomainException.class,
                        e -> assertThat(e.code()).isEqualTo("OFFER_JOB_NOT_ATTACHED"));
        assertThatThrownBy(() -> world.offerOptimization.handle(job(JobType.OPTIMIZE_OFFER,
                new JobRequest.OptimizeOffer(7)))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> world.offerAudit.handle(job(JobType.AUDIT_OFFER, new JobRequest.AuditOffer(7))))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> world.offerAudit.handle(job(JobType.AUDIT_OFFER, new JobRequest.OptimizeOffer(1))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> world.offerOptimization.handle(job(JobType.OPTIMIZE_OFFER,
                new JobRequest.AuditOffer(1)))).isInstanceOf(IllegalArgumentException.class);
        assertThat(world.offerAudit.type()).isEqualTo(JobType.AUDIT_OFFER);
        assertThat(world.offerOptimization.type()).isEqualTo(JobType.OPTIMIZE_OFFER);
    }

    @Test
    void anAttemptThatLostItsClaimStoresNothingAndStartsNothing() {
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        Job audit = world.queue.claimNext(world.clock.instant()).orElseThrow();
        // meanwhile the job ended (another attempt failed it), so this attempt no longer holds it
        world.queue.fail(audit, new JobError("BOOM", "failed", List.of()), world.clock.instant());

        assertThatThrownBy(() -> world.offerAudit.handle(audit)).isInstanceOfSatisfying(DomainException.class,
                e -> assertThat(e.code()).isEqualTo("JOB_SUPERSEDED"));
        OfferVersion version = world.offers.findLatest(OFFER).orElseThrow();
        assertThat(version.audit()).isNull();
        assertThat(version.optimizationJobId()).isNull();
        assertThat(world.queue.jobs.values()).noneMatch(j -> j.type() == JobType.OPTIMIZE_OFFER);
        assertThat(world.offerService.latest(OFFER).status()).isEqualTo(OfferStatus.FAILED);

        world.offerService.reanalyse(OFFER, ModelSelection.NONE);
        world.runner.runNext();
        Job optimization = world.queue.claimNext(world.clock.instant()).orElseThrow();
        world.queue.fail(optimization, new JobError("BOOM", "failed", List.of()), world.clock.instant());
        assertThatThrownBy(() -> world.offerOptimization.handle(optimization))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("JOB_SUPERSEDED"));
        assertThat(world.offers.findVersion(OFFER, 2).orElseThrow().optimization()).isNull();
    }

    @Test
    void aStaleAttemptThatFindsTheAuditStoredHandsNothingOver() {
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        world.runner.runNext();
        OfferVersion audited = world.offers.findLatest(OFFER).orElseThrow();
        UUID queuedOptimization = audited.optimizationJobId();
        // as if the attempt that stored the audit died before attaching the optimization
        world.offers.byKey.put(OFFER.value() + "#1", new OfferVersion(audited.id(), OFFER, 1, audited.contentHash(),
                audited.content(), audited.models(), false, audited.createdAt(), audited.auditJobId(), null,
                audited.audit(), null));

        Job stale = job(JobType.AUDIT_OFFER, new JobRequest.AuditOffer(1));
        assertThatThrownBy(() -> world.offerAudit.handle(stale)).isInstanceOfSatisfying(DomainException.class,
                e -> assertThat(e.code()).isEqualTo("JOB_SUPERSEDED"));
        assertThat(world.offers.findLatest(OFFER).orElseThrow().optimizationJobId()).isNull();

        // the optimization queued earlier is no longer the linked one: it ends without work
        runAll();
        assertThat(world.queue.find(queuedOptimization).orElseThrow().error().code())
                .isEqualTo("OFFER_JOB_NOT_ATTACHED");
        assertThat(world.offers.findLatest(OFFER).orElseThrow().optimization()).isNull();
        assertThat(world.offerService.latest(OFFER).status()).isEqualTo(OfferStatus.FAILED);
    }

    @Test
    void theOptimizationIsLinkedBeforeItsJobExistsAndARetryQueuesALinkedJob() {
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        world.runner.runNext();
        OfferVersion audited = world.offers.findLatest(OFFER).orElseThrow();
        UUID linked = audited.optimizationJobId();
        assertThat(world.queue.find(linked).orElseThrow().status()).isEqualTo(JobStatus.QUEUED);

        // the attempt that linked it died before queueing it
        world.queue.jobs.remove(linked);
        Job audit = world.queue.find(audited.auditJobId()).orElseThrow();
        world.queue.jobs.put(audit.id(), withStatus(audit, JobStatus.RUNNING, null));
        assertThat(world.offerService.latest(OFFER).status()).isEqualTo(OfferStatus.OPTIMIZING);
        world.queue.jobs.put(audit.id(), withStatus(audit, JobStatus.SUCCEEDED, null));
        assertThat(world.offerService.latest(OFFER).error()).isEqualTo(OfferService.NO_JOB);

        // an attempt that lost its claim does not queue it
        assertThatThrownBy(() -> world.offerAudit.handle(job(JobType.AUDIT_OFFER, new JobRequest.AuditOffer(1))))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("JOB_SUPERSEDED"));
        assertThat(world.queue.find(linked)).isEmpty();

        Job retry = claim(JobType.AUDIT_OFFER, new JobRequest.AuditOffer(1));
        world.offerAudit.handle(retry);
        world.offerAudit.handle(retry);
        assertThat(world.queue.jobs.values()).filteredOn(j -> j.type() == JobType.OPTIMIZE_OFFER)
                .extracting(Job::id).containsExactly(linked);
        assertThat(world.offers.findLatest(OFFER).orElseThrow().optimizationJobId()).isEqualTo(linked);
        assertThat(runAll().status()).isEqualTo(OfferStatus.DONE);
    }

    /** A RUNNING job the queue knows, as a worker holds it. */
    private Job claim(JobType type, JobRequest request) {
        Job running = job(type, request);
        world.queue.jobs.put(running.id(), running);
        return running;
    }

    private Job job(JobType type, JobRequest request) {
        return new Job(UUID.randomUUID(), type, OFFER, "h", JobStatus.RUNNING, request, null, null, 1,
                world.clock.instant(), world.clock.instant(), null);
    }

    @Test
    void anAuditThatCannotHandOverFailsTheVersionAndAllowsAnotherRun() {
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        world.runner.runNext();
        OfferVersion audited = world.offers.findLatest(OFFER).orElseThrow();
        OfferVersion noHandover = new OfferVersion(audited.id(), OFFER, 1, audited.contentHash(), audited.content(),
                audited.models(), false, audited.createdAt(), audited.auditJobId(), null, audited.audit(), null);
        world.offers.byKey.put(OFFER.value() + "#1", noHandover);
        Job auditJob = world.queue.find(audited.auditJobId()).orElseThrow();

        for (JobStatus running : List.of(JobStatus.QUEUED, JobStatus.RUNNING)) {
            world.queue.jobs.put(auditJob.id(), withStatus(auditJob, running, null));
            assertThat(world.offerService.latest(OFFER).status()).isEqualTo(OfferStatus.OPTIMIZING);
        }
        world.queue.jobs.put(auditJob.id(), withStatus(auditJob, JobStatus.SUCCEEDED, null));
        assertThat(world.offerService.latest(OFFER).error()).isEqualTo(OfferService.NO_JOB);
        JobError failure = new JobError("QUEUE_DOWN", "could not submit", List.of());
        world.queue.jobs.put(auditJob.id(), withStatus(auditJob, JobStatus.FAILED, failure));
        OfferView failed = world.offerService.latest(OFFER);
        assertThat(failed.status()).isEqualTo(OfferStatus.FAILED);
        assertThat(failed.error()).isEqualTo(failure);
        assertThat(world.offerService.reanalyse(OFFER, ModelSelection.NONE).version()).isEqualTo(2);
    }

    @Test
    void aSnapshotReadBeforeTheHandoverFollowsTheStoredVersion() {
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        world.runner.runNext();
        OfferVersion attached = world.offers.findLatest(OFFER).orElseThrow();
        // as read by a request just before the audit job attached the optimization
        OfferVersion snapshot = new OfferVersion(attached.id(), OFFER, 1, attached.contentHash(), attached.content(),
                attached.models(), false, attached.createdAt(), attached.auditJobId(), null, attached.audit(), null);

        OfferView handingOver = world.offerService.view(snapshot);
        assertThat(handingOver.status()).isEqualTo(OfferStatus.OPTIMIZING);
        // the job reported is the optimization the stored version links, not the finished audit
        assertThat(OfferService.activeJob(handingOver)).isEqualTo(attached.optimizationJobId()).isNotNull();
        runAll();
        assertThat(world.offerService.view(snapshot).status()).isEqualTo(OfferStatus.DONE);
    }

    private static Job withStatus(Job job, JobStatus status, JobError error) {
        return new Job(job.id(), job.type(), job.externalId(), job.requestHash(), status, job.request(),
                job.resultRef(), error, job.attempts(), job.runAfter(), job.createdAt(), job.finishedAt());
    }

    @Test
    void failingImageServersLeaveTheImageOutUnlessTheWorkerIsInterrupted() {
        String down = "https://down.example/1.jpg";
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro",
                List.of(SourceImage.ofUrl(URI.create(down))), ModelSelection.of(LlmStage.OFFER_AUDIT, "vision"),
                false));
        assertThat(runAll().status()).isEqualTo(OfferStatus.DONE);
        assertThat(world.llm.offerInputs.getFirst().images().getFirst().unavailableReason())
                .startsWith("the image could not be downloaded: image server answered HTTP 503");
        assertThat(world.offers.findLatest(OFFER).orElseThrow().audit().modelVersion())
                .isEqualTo(world.llmAdmin.model("vision").version());

        world.offerService.reanalyse(OFFER, ModelSelection.of(LlmStage.OFFER_AUDIT, "vision"));
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> world.offerAudit.handle(job(JobType.AUDIT_OFFER, new JobRequest.AuditOffer(2))))
                    .isInstanceOf(TransientFailureException.class);
        } finally {
            assertThat(Thread.interrupted()).isTrue();
        }
    }

    @Test
    void inlineImagesAreStoredOnlyWithAnAcceptedVersionAndKeepTheirMediaType() {
        String bytes = Base64.getEncoder().encodeToString("same-bytes".getBytes(StandardCharsets.UTF_8));
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        assertThatThrownBy(() -> world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro",
                List.of(new SourceImage(null, bytes, "image/png", null)), ModelSelection.NONE, false)))
                .isInstanceOf(ConflictException.class);
        assertThat(world.offers.images).isEmpty();
        runAll();

        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro",
                List.of(new SourceImage(null, bytes, "image/png", null)), ModelSelection.NONE, false));
        runAll();
        assertThat(world.offers.images).hasSize(1);
        OfferSubmissionResult corrected = world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro",
                List.of(new SourceImage(null, bytes, "image/webp", null)), ModelSelection.NONE, false));
        assertThat(corrected.unchanged()).isFalse();
        assertThat(world.offers.images).hasSize(1);
        assertThat(world.offerService.image(OFFER, 2, 0).mediaType()).isEqualTo("image/png");
        assertThat(world.offerService.image(OFFER, 3, 0).mediaType()).isEqualTo("image/webp");
    }

    @Test
    void theSameContentHashesAlikeAndEveryFieldCounts() {
        world.offerService.submit(offer("Szkło hartowane do iPhone 16 Pro"));
        String hash = world.offers.findLatest(OFFER).orElseThrow().contentHash();
        assertThat(hash).hasSize(64);
        assertThat(Map.of("a", hash)).containsValue(world.offers.findLatest(OFFER).orElseThrow().content().hash());
    }
}
