package pl.descgen.core.application;

import java.net.URI;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.Hashing;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.common.RawJson;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobError;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.job.JobType;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.offer.OfferContent;
import pl.descgen.core.offer.OfferImage;
import pl.descgen.core.offer.OfferStatus;
import pl.descgen.core.offer.OfferSubmission;
import pl.descgen.core.offer.OfferSubmissionResult;
import pl.descgen.core.offer.OfferVersion;
import pl.descgen.core.offer.OfferView;
import pl.descgen.core.port.in.OfferUseCases;
import pl.descgen.core.port.out.IdGenerator;
import pl.descgen.core.port.out.ImageFetcher;
import pl.descgen.core.port.out.JobQueue;
import pl.descgen.core.port.out.OfferRepository;
import pl.descgen.core.port.out.StructuredDataRepository;
import pl.descgen.core.product.SourceImage;

/** Ingests offers as versions and reports where their analysis stands. */
public final class OfferService implements OfferUseCases {

    static final int MAX_TITLE_CHARS = 500;
    static final int MAX_IMAGES = 16;
    static final int MAX_JSON_CHARS = 500_000;
    /** Raster formats the models read; anything else (SVG above all) could carry script when served back. */
    static final Set<String> INLINE_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "image/gif");
    static final JobError NO_JOB = new JobError("NO_JOB", "the analysis was never started; send the offer again",
            List.of());

    private final OfferRepository offers;
    private final StructuredDataRepository structured;
    private final ImageFetcher images;
    private final JobQueue jobs;
    private final JobSubmitter submitter;
    private final IdGenerator ids;
    private final Clock clock;

    public OfferService(OfferRepository offers, StructuredDataRepository structured, ImageFetcher images,
            JobQueue jobs, JobSubmitter submitter, IdGenerator ids, Clock clock) {
        this.offers = offers;
        this.structured = structured;
        this.images = images;
        this.jobs = jobs;
        this.submitter = submitter;
        this.ids = ids;
        this.clock = clock;
    }

    @Override
    public OfferSubmissionResult submit(OfferSubmission submission) {
        // inline images are decoded and checked here but stored only once a version is accepted
        Map<String, ImageBlob> inline = new LinkedHashMap<>();
        OfferContent content = content(submission, inline);
        ExternalId offerId = submission.offerId();
        Optional<OfferVersion> latest = offers.findLatest(offerId);
        if (latest.isPresent()) {
            OfferView current = view(latest.get());
            boolean same = latest.get().contentHash().equals(content.hash());
            if (same && !submission.force() && current.status() != OfferStatus.FAILED) {
                return new OfferSubmissionResult(offerId, latest.get().version(), activeJob(current), true,
                        current.status());
            }
            if (current.status().active()) {
                throw new ConflictException("OFFER_ANALYSIS_RUNNING", "version " + latest.get().version()
                        + " of offer " + offerId + " is still being analysed; send again when it has finished",
                        String.valueOf(activeJob(current)));
            }
        }
        return start(offerId, latest, content, submission.models(), inline);
    }

    @Override
    public OfferSubmissionResult reanalyse(ExternalId offerId, ModelSelection models) {
        OfferVersion latest = offers.findLatest(offerId)
                .orElseThrow(() -> new NotFoundException("offer", offerId.value()));
        OfferView current = view(latest);
        if (current.status().active()) {
            throw new ConflictException("OFFER_ANALYSIS_RUNNING", "version " + latest.version() + " of offer "
                    + offerId + " is still being analysed; try again when it has finished",
                    String.valueOf(activeJob(current)));
        }
        return start(offerId, Optional.of(latest), latest.content(), models, Map.of());
    }

    private OfferSubmissionResult start(ExternalId offerId, Optional<OfferVersion> latest, OfferContent content,
            ModelSelection models, Map<String, ImageBlob> inline) {
        int number = latest.map(v -> v.version() + 1).orElse(1);
        boolean forced = latest.isPresent() && latest.get().contentHash().equals(content.hash());
        offers.insert(OfferVersion.ingested(ids.newId(), offerId, number, content, models, forced, clock.instant()),
                inline);
        JobTicket ticket = submitter.submit(JobType.AUDIT_OFFER, offerId, new JobRequest.AuditOffer(number));
        offers.attachAuditJob(offerId, number, ticket.jobId());
        return new OfferSubmissionResult(offerId, number, ticket.jobId(), false, OfferStatus.QUEUED);
    }

    /** The job working on the version as the view saw it (which may be newer than the one first read). */
    static @Nullable UUID activeJob(OfferView view) {
        if (!view.status().active()) {
            return null;
        }
        OfferVersion version = view.version();
        return version.optimizationJobId() != null ? version.optimizationJobId() : version.auditJobId();
    }

    private OfferContent content(OfferSubmission s, Map<String, ImageBlob> inline) {
        String title = s.title().strip();
        if (title.isEmpty() || title.length() > MAX_TITLE_CHARS) {
            throw new InvalidInputException("title must have 1 to " + MAX_TITLE_CHARS + " characters");
        }
        if (s.images().size() > MAX_IMAGES) {
            throw new InvalidInputException("an offer has at most " + MAX_IMAGES + " images");
        }
        limit(s.description());
        limit(s.parameters());
        limit(s.keywordEvidence());
        limit(s.performance());
        limit(s.gpsr());
        ExternalId productId = s.productId();
        Integer dataVersion = productId == null ? null : structured.findLatest(productId)
                .orElseThrow(() -> new NotFoundException("structured data of product", productId.value())).version();
        String rawCategory = s.category();
        String category = rawCategory == null || rawCategory.isBlank() ? null : rawCategory.strip();
        return new OfferContent(title, s.description(), gallery(s.images(), inline), category, s.parameters(),
                s.keywordEvidence(), s.performance(), s.gpsr(), productId, dataVersion);
    }

    private static void limit(@Nullable RawJson json) {
        if (json != null && json.length() > MAX_JSON_CHARS) {
            throw new InvalidInputException("each JSON part of an offer is limited to " + MAX_JSON_CHARS
                    + " characters");
        }
    }

    private List<OfferImage> gallery(List<SourceImage> sources, Map<String, ImageBlob> inline) {
        List<OfferImage> out = new ArrayList<>();
        for (SourceImage source : sources) {
            int position = out.size();
            URI url = source.url();
            if (url != null) {
                String scheme = url.getScheme();
                if (!url.isAbsolute() || url.getHost() == null || !("https".equals(scheme) || "http".equals(scheme))) {
                    throw new InvalidInputException("image " + position + " needs an absolute http(s) URL");
                }
                out.add(OfferImage.ofUrl(position, url));
            } else {
                String mediaType = String.valueOf(source.mediaType()).strip();
                if (!INLINE_TYPES.contains(mediaType)) {
                    throw new InvalidInputException("inline image " + position + " must be one of " + INLINE_TYPES);
                }
                ImageBlob blob = images.fromBase64(String.valueOf(source.base64()), mediaType);
                String sha = Hashing.sha256Hex(blob.bytes());
                inline.put(sha, blob);
                out.add(OfferImage.inline(position, sha, blob.mediaType()));
            }
        }
        return out;
    }

    @Override
    public OfferView latest(ExternalId offerId) {
        return view(offers.findLatest(offerId).orElseThrow(() -> new NotFoundException("offer", offerId.value())));
    }

    @Override
    public OfferView version(ExternalId offerId, int version) {
        return view(offers.findVersion(offerId, version)
                .orElseThrow(() -> new NotFoundException("offer version", offerId + " v" + version)));
    }

    @Override
    public List<OfferView> versions(ExternalId offerId) {
        List<OfferVersion> all = offers.versions(offerId);
        if (all.isEmpty()) {
            throw new NotFoundException("offer", offerId.value());
        }
        return all.stream().map(this::view).toList();
    }

    @Override
    public List<OfferView> offers(int limit) {
        return offers.latestPerOffer(limit).stream().map(this::view).toList();
    }

    @Override
    public ImageBlob image(ExternalId offerId, int version, int position) {
        OfferVersion found = version(offerId, version).version();
        OfferImage image = found.content().images().stream().filter(i -> i.position() == position).findFirst()
                .orElseThrow(() -> new NotFoundException("offer image", offerId + " v" + version + " #" + position));
        if (!image.isInline()) {
            throw new NotFoundException("inline offer image", offerId + " v" + version + " #" + position);
        }
        ImageBlob stored = offers.findImage(String.valueOf(image.sha256()))
                .orElseThrow(() -> new NotFoundException("offer image", offerId + " v" + version + " #" + position));
        return new ImageBlob(stored.bytes(), String.valueOf(image.mediaType()));
    }

    /** The status follows the steps' jobs: a finished step's result is stored before its job succeeds. */
    OfferView view(OfferVersion version) {
        if (version.optimization() != null) {
            return new OfferView(version, OfferStatus.DONE, null);
        }
        UUID optimization = version.optimizationJobId();
        if (optimization != null) {
            if (jobs.find(optimization).isEmpty()) {
                // linked but not queued yet: the audit job queues it right after linking, or its retry does
                return auditStillRunning(version) ? new OfferView(version, OfferStatus.OPTIMIZING, null)
                        : new OfferView(version, OfferStatus.FAILED, NO_JOB);
            }
            return fromJob(version, optimization, OfferStatus.OPTIMIZING, OfferStatus.OPTIMIZING);
        }
        UUID audit = version.auditJobId();
        if (audit == null) {
            return new OfferView(version, OfferStatus.FAILED, NO_JOB);
        }
        if (version.audit() != null) {
            // stored, but the optimization job is not attached yet: the audit job is still handing over, or failed
            return handover(version, audit);
        }
        return fromJob(version, audit, OfferStatus.QUEUED, OfferStatus.AUDITING);
    }

    private boolean auditStillRunning(OfferVersion version) {
        UUID audit = version.auditJobId();
        return audit != null && jobs.find(audit)
                .filter(j -> j.status() == JobStatus.QUEUED || j.status() == JobStatus.RUNNING).isPresent();
    }

    private OfferView handover(OfferVersion version, UUID auditJob) {
        Optional<Job> job = jobs.find(auditJob);
        if (job.isPresent() && (job.get().status() == JobStatus.QUEUED || job.get().status() == JobStatus.RUNNING)) {
            return new OfferView(version, OfferStatus.OPTIMIZING, job.get().error());
        }
        // the audit job has ended; the version read before may predate the optimization it attached
        Optional<OfferVersion> reloaded = offers.findVersion(version.offerId(), version.version());
        if (reloaded.isPresent()
                && (reloaded.get().optimizationJobId() != null || reloaded.get().optimization() != null)) {
            return view(reloaded.get());
        }
        JobError error = job.isPresent() && job.get().status() == JobStatus.FAILED ? job.get().error() : null;
        return new OfferView(version, OfferStatus.FAILED, error == null ? NO_JOB : error);
    }

    private OfferView fromJob(OfferVersion version, UUID jobId, OfferStatus queued, OfferStatus running) {
        Optional<Job> job = jobs.find(jobId);
        if (job.isEmpty()) {
            return new OfferView(version, OfferStatus.FAILED, NO_JOB);
        }
        JobStatus status = job.get().status();
        if (status == JobStatus.FAILED) {
            return new OfferView(version, OfferStatus.FAILED, job.get().error());
        }
        if (status == JobStatus.QUEUED) {
            // a retry waits as QUEUED, with the error that caused it
            return new OfferView(version, queued, job.get().error());
        }
        return new OfferView(version, status == JobStatus.RUNNING ? running : OfferStatus.OPTIMIZING, null);
    }
}
