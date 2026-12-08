package pl.descgen.core.application;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobType;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferChecks;
import pl.descgen.core.offer.OfferStepResult;
import pl.descgen.core.offer.OfferVersion;
import pl.descgen.core.port.out.ImageFetcher;
import pl.descgen.core.port.out.LlmGateway;
import pl.descgen.core.port.out.OfferRepository;
import pl.descgen.core.port.out.StructuredDataRepository;
import pl.descgen.core.prompt.EffectivePrompt;

/** Scores an offer version, then starts its optimization. */
public final class OfferAuditJobHandler implements JobHandler {

    private final OfferRepository offers;
    private final OfferInputs inputs;
    private final LlmGateway llm;
    private final ModelResolver models;
    private final PromptResolver prompts;
    private final JobSubmitter submitter;
    private final Clock clock;
    private final OfferChecks checks = new OfferChecks();

    public OfferAuditJobHandler(OfferRepository offers, StructuredDataRepository structured, ImageFetcher fetcher,
            LlmGateway llm, ModelResolver models, PromptResolver prompts, JobSubmitter submitter, Clock clock) {
        this.offers = offers;
        this.inputs = new OfferInputs(offers, structured, fetcher, clock);
        this.llm = llm;
        this.models = models;
        this.prompts = prompts;
        this.submitter = submitter;
        this.clock = clock;
    }

    @Override
    public JobType type() {
        return JobType.AUDIT_OFFER;
    }

    @Override
    public String handle(Job job) {
        if (!(job.request() instanceof JobRequest.AuditOffer request)) {
            throw new IllegalArgumentException("not an offer audit job: " + job.id());
        }
        ExternalId offerId = Objects.requireNonNull(job.externalId(), "externalId");
        OfferVersion version = offers.findVersion(offerId, request.version())
                .orElseThrow(() -> new NotFoundException("offer version", offerId + " v" + request.version()));
        int number = version.version();
        // a retry after the audit was stored but before the next job was attached only attaches it
        if (version.audit() == null) {
            ResolvedModel model = models.resolve(LlmStage.OFFER_AUDIT, version.models());
            EffectivePrompt prompt = prompts.resolve(LlmStage.OFFER_AUDIT, null);
            OfferAudit audit = llm.auditOffer(inputs.build(version, model), prompt.version().body(), model);
            boolean stored = offers.saveAudit(offerId, number, new OfferStepResult<>(audit, model.model().name(),
                    model.model().version(), prompt.version().label(), clock.instant(), checks.audit(audit)), job);
            if (!stored && reload(offerId, number).audit() == null) {
                throw superseded(job);
            }
        }
        // the optimization is linked before its job is queued, so it never runs unlinked
        UUID optimization = reload(offerId, number).optimizationJobId();
        if (optimization == null) {
            UUID reserved = submitter.reserveId();
            if (!offers.attachOptimizationJob(offerId, number, reserved, job)) {
                throw superseded(job);
            }
            optimization = reserved;
        }
        // also queues a job linked by an attempt that died before queueing it; a no-op if it exists
        if (!submitter.submitAs(optimization, JobType.OPTIMIZE_OFFER, offerId, new JobRequest.OptimizeOffer(number),
                job)) {
            throw superseded(job);
        }
        return ResultPaths.offer(offerId, number);
    }

    private OfferVersion reload(ExternalId offerId, int version) {
        return offers.findVersion(offerId, version)
                .orElseThrow(() -> new NotFoundException("offer version", offerId + " v" + version));
    }

    /** This attempt lost its claim (requeued as stale, or the job ended meanwhile); it stores nothing. */
    static ConflictException superseded(Job job) {
        return new ConflictException("JOB_SUPERSEDED", "attempt " + job.attempts() + " of job " + job.id()
                + " no longer holds it; its result was not stored", job.id().toString());
    }
}
