package pl.descgen.core.testing;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.job.Job;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferStepResult;
import pl.descgen.core.offer.OfferVersion;
import pl.descgen.core.port.out.OfferRepository;

/** Offer versions and inline images in memory. */
public final class InMemoryOffers implements OfferRepository {

    public final Map<String, OfferVersion> byKey = new LinkedHashMap<>();
    public final Map<String, ImageBlob> images = new HashMap<>();
    /** Whether a job still holds its claim; the world points it at its job queue. */
    public Predicate<Job> claims = claim -> true;

    private static String key(ExternalId offerId, int version) {
        return offerId.value() + "#" + version;
    }

    @Override
    public void insert(OfferVersion version, Map<String, ImageBlob> inlineImages) {
        if (byKey.putIfAbsent(key(version.offerId(), version.version()), version) != null) {
            throw new ConflictException("VERSION_CLASH", "taken", version.offerId().value());
        }
        inlineImages.forEach(images::putIfAbsent);
    }

    @Override
    public Optional<OfferVersion> findLatest(ExternalId offerId) {
        return versions(offerId).stream().findFirst();
    }

    @Override
    public Optional<OfferVersion> findVersion(ExternalId offerId, int version) {
        return Optional.ofNullable(byKey.get(key(offerId, version)));
    }

    @Override
    public List<OfferVersion> versions(ExternalId offerId) {
        return byKey.values().stream().filter(v -> v.offerId().equals(offerId))
                .sorted(Comparator.comparingInt(OfferVersion::version).reversed()).toList();
    }

    @Override
    public List<OfferVersion> latestPerOffer(int limit) {
        Map<ExternalId, OfferVersion> latest = new LinkedHashMap<>();
        for (OfferVersion v : byKey.values()) {
            latest.merge(v.offerId(), v, (a, b) -> a.version() >= b.version() ? a : b);
        }
        List<OfferVersion> out = new ArrayList<>(latest.values());
        out.sort(Comparator.comparing(OfferVersion::createdAt).reversed());
        return out.stream().limit(limit).toList();
    }

    private void update(ExternalId offerId, int version, UnaryOperator<OfferVersion> change) {
        byKey.computeIfPresent(key(offerId, version), (k, v) -> change.apply(v));
    }

    @Override
    public void attachAuditJob(ExternalId offerId, int version, UUID jobId) {
        update(offerId, version, v -> new OfferVersion(v.id(), v.offerId(), v.version(), v.contentHash(), v.content(),
                v.models(), v.forced(), v.createdAt(), jobId, v.optimizationJobId(), v.audit(), v.optimization()));
    }

    @Override
    public boolean attachOptimizationJob(ExternalId offerId, int version, UUID jobId, Job claim) {
        OfferVersion current = byKey.get(key(offerId, version));
        if (current == null || current.optimizationJobId() != null || !claims.test(claim)) {
            return false;
        }
        update(offerId, version, v -> new OfferVersion(v.id(), v.offerId(), v.version(), v.contentHash(), v.content(),
                v.models(), v.forced(), v.createdAt(), v.auditJobId(), jobId, v.audit(), v.optimization()));
        return true;
    }

    @Override
    public boolean saveAudit(ExternalId offerId, int version, OfferStepResult<OfferAudit> audit, Job claim) {
        OfferVersion current = byKey.get(key(offerId, version));
        if (current == null || current.audit() != null || !claims.test(claim)) {
            return false;
        }
        update(offerId, version, v -> new OfferVersion(v.id(), v.offerId(), v.version(), v.contentHash(), v.content(),
                v.models(), v.forced(), v.createdAt(), v.auditJobId(), v.optimizationJobId(), audit, v.optimization()));
        return true;
    }

    @Override
    public boolean saveOptimization(ExternalId offerId, int version, OfferStepResult<OfferOptimization> optimization,
            Job claim) {
        OfferVersion current = byKey.get(key(offerId, version));
        if (current == null || current.optimization() != null || !claims.test(claim)) {
            return false;
        }
        update(offerId, version, v -> new OfferVersion(v.id(), v.offerId(), v.version(), v.contentHash(), v.content(),
                v.models(), v.forced(), v.createdAt(), v.auditJobId(), v.optimizationJobId(), v.audit(), optimization));
        return true;
    }

    @Override
    public Optional<ImageBlob> findImage(String sha256) {
        return Optional.ofNullable(images.get(sha256));
    }
}
