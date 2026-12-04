package pl.descgen.core.application;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.extraction.ProductIdentity;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.job.JobType;
import pl.descgen.core.port.in.StructuredDataUseCases;
import pl.descgen.core.port.out.GalleryUrlRepository;
import pl.descgen.core.port.out.IdGenerator;
import pl.descgen.core.port.out.StructuredDataRepository;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.FactKeys;
import pl.descgen.core.product.GalleryUrls;
import pl.descgen.core.product.Provenance;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.product.StructuredDataSummary;

/** Structured data use cases. Every change creates a new immutable version. */
public final class StructuredDataService implements StructuredDataUseCases {

    static final int MAX_VALUE_CHARS = 2_000;

    private final StructuredDataRepository structured;
    private final GalleryUrlRepository galleries;
    private final CategoryAssigner assigner;
    private final JobSubmitter submitter;
    private final IdGenerator ids;
    private final Clock clock;

    public StructuredDataService(StructuredDataRepository structured, GalleryUrlRepository galleries,
            CategoryAssigner assigner, JobSubmitter submitter, IdGenerator ids, Clock clock) {
        this.structured = structured;
        this.galleries = galleries;
        this.assigner = assigner;
        this.submitter = submitter;
        this.ids = ids;
        this.clock = clock;
    }

    @Override
    public JobTicket submitExtraction(ExternalId externalId, JobRequest.Extraction request) {
        CategoryId categoryId = request.categoryId();
        if (categoryId != null) {
            assigner.manual(categoryId);
        }
        return submitter.submit(JobType.EXTRACT_STRUCTURED_DATA, externalId, request);
    }

    @Override
    public StructuredData latest(ExternalId externalId) {
        return structured.findLatest(externalId)
                .orElseThrow(() -> new NotFoundException("structured data of product", externalId.value()));
    }

    @Override
    public StructuredData version(ExternalId externalId, int version) {
        return structured.findVersion(externalId, version)
                .orElseThrow(() -> new NotFoundException("structured data version", externalId + " v" + version));
    }

    @Override
    public List<StructuredDataSummary> versions(ExternalId externalId) {
        List<StructuredDataSummary> versions = structured.versions(externalId);
        if (versions.isEmpty()) {
            throw new NotFoundException("structured data of product", externalId.value());
        }
        return versions;
    }

    @Override
    public StructuredData patchFacts(ExternalId externalId, Map<String, Optional<List<String>>> changes) {
        if (changes.isEmpty()) {
            throw new InvalidInputException("no changes given");
        }
        StructuredData current = latest(externalId);
        List<Fact> facts = new ArrayList<>(current.facts());
        for (Map.Entry<String, Optional<List<String>>> change : changes.entrySet()) {
            String key = change.getKey().strip();
            if (key.isEmpty()) {
                throw new InvalidInputException("fact key must not be blank");
            }
            facts.removeIf(f -> f.key().equals(key));
            if (change.getValue().isPresent()) {
                List<String> values = cleanValues(key, change.getValue().get());
                facts.add(new Fact(key, values, null, List.of(Provenance.manual()), 1.0));
            }
        }
        facts.sort((a, b) -> a.key().compareTo(b.key()));
        // base + 1, not nextVersion(): a correction that raced another one clashes instead of overwriting it
        StructuredData next = current.withFacts(ids.newId(), current.version() + 1, facts, clock.instant());
        structured.save(next);
        return next;
    }

    private static List<String> cleanValues(String key, List<String> values) {
        List<String> out = values.stream().map(String::strip).filter(v -> !v.isEmpty()).toList();
        if (out.isEmpty()) {
            throw new InvalidInputException("fact " + key + " needs at least one value (or null to remove it)");
        }
        if (out.size() > 1 && !FactKeys.isMultiValued(key)) {
            throw new InvalidInputException("fact " + key + " takes a single value");
        }
        if (out.stream().anyMatch(v -> v.length() > MAX_VALUE_CHARS)) {
            throw new InvalidInputException("fact values are limited to " + MAX_VALUE_CHARS + " characters");
        }
        return out;
    }

    @Override
    public StructuredData setCategory(ExternalId externalId, CategoryId categoryId) {
        assigner.manual(categoryId);
        StructuredData current = latest(externalId);
        StructuredData next = current.withCategory(ids.newId(), current.version() + 1, categoryId,
                clock.instant());
        structured.save(next);
        Optional<String> type = current.firstValue(FactKeys.PRODUCT_TYPE);
        type.ifPresent(t -> assigner.remember(new ProductIdentity(t, current.firstValue(FactKeys.BRAND).orElse(null),
                current.firstValue(FactKeys.SERIES).orElse(null)), categoryId));
        return next;
    }

    @Override
    public void setGalleryUrl(ExternalId externalId, String imageId, String galleryUrl) {
        StructuredData current = latest(externalId);
        if (current.image(imageId).isEmpty()) {
            throw new NotFoundException("image", imageId);
        }
        try {
            URI uri = new URI(galleryUrl);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null) {
                throw new InvalidInputException("gallery URL must be an absolute https URL");
            }
        } catch (URISyntaxException e) {
            throw new InvalidInputException("INVALID_INPUT", "gallery URL is not a valid URL: " + e.getMessage(), e);
        }
        galleries.set(externalId, imageId, galleryUrl);
    }

    @Override
    public Map<String, String> galleryUrls(ExternalId externalId) {
        return galleries.findAll(externalId);
    }

    @Override
    public Map<String, String> galleryUrls(StructuredData version) {
        return GalleryUrls.forVersion(version, latest(version.externalId()), galleries.findAll(version.externalId()));
    }
}
