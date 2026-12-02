package pl.descgen.core.application;

import java.util.List;
import java.util.Optional;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.description.Description;
import pl.descgen.core.description.DescriptionSummary;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.job.JobType;
import pl.descgen.core.port.in.DescriptionUseCases;
import pl.descgen.core.port.in.DescriptionView;
import pl.descgen.core.port.out.DescriptionRepository;
import pl.descgen.core.port.out.GalleryUrlRepository;
import pl.descgen.core.port.out.StructuredDataRepository;
import pl.descgen.core.product.GalleryUrls;
import pl.descgen.core.product.StructuredData;

/** Description use cases. A description is stale when the latest structured data hashes differently. */
public final class DescriptionService implements DescriptionUseCases {

    private final DescriptionRepository descriptions;
    private final StructuredDataRepository structured;
    private final GalleryUrlRepository galleries;
    private final JobSubmitter submitter;

    public DescriptionService(DescriptionRepository descriptions, StructuredDataRepository structured,
            GalleryUrlRepository galleries, JobSubmitter submitter) {
        this.descriptions = descriptions;
        this.structured = structured;
        this.galleries = galleries;
        this.submitter = submitter;
    }

    @Override
    public JobTicket submit(ExternalId externalId, JobRequest.GenerateDescription request) {
        Integer version = request.structuredDataVersion();
        Optional<StructuredData> data = version == null
                ? structured.findLatest(externalId)
                : structured.findVersion(externalId, version);
        StructuredData found = data.orElseThrow(() -> new NotFoundException("structured data of product",
                externalId + (version == null ? "" : " v" + version)));
        // Pin "latest" to the version found now: the request then differs once newer data exists,
        // so it is not mistaken for a repeat of the job that described the older data.
        JobRequest.GenerateDescription pinned = version != null ? request
                : new JobRequest.GenerateDescription(found.version(), request.language(), request.models(),
                        request.polish(), request.templateMode());
        return submitter.submit(JobType.GENERATE_DESCRIPTION, externalId, pinned);
    }

    @Override
    public DescriptionView latest(ExternalId externalId) {
        Description description = descriptions.findLatest(externalId)
                .orElseThrow(() -> new NotFoundException("description of product", externalId.value()));
        return view(description);
    }

    @Override
    public DescriptionView version(ExternalId externalId, int version) {
        Description description = descriptions.findVersion(externalId, version)
                .orElseThrow(() -> new NotFoundException("description version", externalId + " v" + version));
        return view(description);
    }

    @Override
    public List<DescriptionSummary> versions(ExternalId externalId) {
        if (structured.findLatest(externalId).isEmpty()) {
            throw new NotFoundException("structured data of product", externalId.value());
        }
        return descriptions.versions(externalId);
    }

    private DescriptionView view(Description description) {
        StructuredData latest = structured.findLatest(description.externalId())
                .orElseThrow(() -> new IllegalStateException("description without structured data"));
        boolean stale = !latest.contentHash().equals(description.structuredDataHash());
        StructuredData described = structured.findVersion(description.externalId(),
                description.structuredDataVersion()).orElse(latest);
        return new DescriptionView(description, stale, latest.version(),
                GalleryUrls.forVersion(described, latest, galleries.findAll(description.externalId())),
                descriptions.nextVersion(description.externalId()) - 1);
    }
}
