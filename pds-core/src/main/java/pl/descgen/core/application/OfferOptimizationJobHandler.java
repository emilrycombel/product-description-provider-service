package pl.descgen.core.application;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.job.JobType;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferChecks;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferStepResult;
import pl.descgen.core.offer.OfferVersion;
import pl.descgen.core.port.out.ImageFetcher;
import pl.descgen.core.port.out.JobQueue;
import pl.descgen.core.port.out.LlmGateway;
import pl.descgen.core.port.out.OfferRepository;
import pl.descgen.core.port.out.StructuredDataRepository;
import pl.descgen.core.prompt.EffectivePrompt;

/** Writes optimization hints for an audited offer version. */
public final class OfferOptimizationJobHandler implements JobHandler {

    private final OfferRepository offers;
    private final OfferInputs inputs;
    private final LlmGateway llm;
    private final ModelResolver models;
    private final PromptResolver prompts;
    private final JobQueue jobs;
    private final Clock clock;
    private final OfferChecks checks = new OfferChecks();

    public OfferOptimizationJobHandler(OfferRepository offers, StructuredDataRepository structured,
            ImageFetcher fetcher, LlmGateway llm, ModelResolver models, PromptResolver prompts, JobQueue jobs,
            Clock clock) {
        this.offers = offers;
        this.inputs = new OfferInputs(offers, structured, fetcher, clock);
        this.llm = llm;
        this.models = models;
        this.prompts = prompts;
        this.jobs = jobs;
        this.clock = clock;
    }

    @Override
    public JobType type() {
        return JobType.OPTIMIZE_OFFER;
    }

    /**
     * The audit job attaches this job right after submitting it. While that audit job still runs, the
     * attachment may yet come, so this is retried; once it has ended, this job was never attached (its
     * attempt lost the claim) and ends at once, without work, so it holds no slot for a later optimization.
     */
    private void notAttached(Job job, OfferVersion version) {
        UUID auditJob = version.auditJobId();
        boolean handingOver = auditJob != null && jobs.find(auditJob)
                .filter(j -> j.status() == JobStatus.QUEUED || j.status() == JobStatus.RUNNING).isPresent();
        String what = "job " + job.id() + " is not attached to offer " + version.offerId() + " v" + version.version();
        if (handingOver) {
            throw new TransientFailureException(what + " yet");
        }
        throw new ConflictException("OFFER_JOB_NOT_ATTACHED", what + "; its audit has ended", job.id().toString());
    }

    @Override
    public String handle(Job job) {
        if (!(job.request() instanceof JobRequest.OptimizeOffer request)) {
            throw new IllegalArgumentException("not an offer optimization job: " + job.id());
        }
        ExternalId offerId = Objects.requireNonNull(job.externalId(), "externalId");
        OfferVersion version = offers.findVersion(offerId, request.version())
                .orElseThrow(() -> new NotFoundException("offer version", offerId + " v" + request.version()));
        if (!job.id().equals(version.optimizationJobId())) {
            notAttached(job, version);
        }
        OfferStepResult<OfferAudit> audit = version.audit();
        if (audit == null) {
            throw new ConflictException("OFFER_NOT_AUDITED", "offer " + offerId + " v" + version.version()
                    + " has no audit to optimise from", null);
        }
        if (version.optimization() == null) {
            ResolvedModel model = models.resolve(LlmStage.OFFER_OPTIMIZATION, version.models());
            EffectivePrompt prompt = prompts.resolve(LlmStage.OFFER_OPTIMIZATION, null);
            OfferOptimization optimization = llm.optimizeOffer(inputs.build(version, model), audit.answer(),
                    prompt.version().body(), model);
            boolean stored = offers.saveOptimization(offerId, version.version(), new OfferStepResult<>(optimization,
                    model.model().name(), model.model().version(), prompt.version().label(), clock.instant(),
                    checks.optimization(optimization, version.content())), job);
            if (!stored && offers.findVersion(offerId, version.version()).filter(v -> v.optimization() != null)
                    .isEmpty()) {
                throw OfferAuditJobHandler.superseded(job);
            }
        }
        return ResultPaths.offer(offerId, version.version());
    }
}
