package pl.descgen.core.application;

import java.time.Clock;
import java.util.Objects;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobTicket;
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
        // a retry after the audit was stored but before the next job was submitted only submits it
        if (version.audit() == null) {
            ResolvedModel model = models.resolve(LlmStage.OFFER_AUDIT, version.models());
            EffectivePrompt prompt = prompts.resolve(LlmStage.OFFER_AUDIT, null);
            OfferAudit audit = llm.auditOffer(inputs.build(version, model), prompt.version().body(), model);
            // false: another attempt of this job stored its audit first, and that one stays
            offers.saveAudit(offerId, version.version(), new OfferStepResult<>(audit, model.model().name(),
                    model.model().version(), prompt.version().label(), clock.instant(), checks.audit(audit)));
        }
        OfferVersion current = offers.findVersion(offerId, version.version()).orElse(version);
        if (current.optimizationJobId() == null) {
            JobTicket next = submitter.submit(JobType.OPTIMIZE_OFFER, offerId,
                    new JobRequest.OptimizeOffer(version.version()));
            offers.attachOptimizationJob(offerId, version.version(), next.jobId());
        }
        return ResultPaths.offer(offerId, version.version());
    }
}
