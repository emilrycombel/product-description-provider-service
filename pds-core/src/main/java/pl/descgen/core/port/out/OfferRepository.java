package pl.descgen.core.port.out;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.job.Job;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferStepResult;
import pl.descgen.core.offer.OfferVersion;

/** Offer versions with their analyses, and the inline images they refer to. */
public interface OfferRepository {

    /**
     * Stores a new version and the inline images it refers to, in one transaction: if the version cannot be
     * stored (an existing (offer, version) raises a ConflictException), no image is stored either. Images
     * already stored under the same SHA-256 are kept.
     */
    void insert(OfferVersion version, Map<String, ImageBlob> inlineImages);

    Optional<OfferVersion> findLatest(ExternalId offerId);

    Optional<OfferVersion> findVersion(ExternalId offerId, int version);

    /** Every version of the offer, newest first. */
    List<OfferVersion> versions(ExternalId offerId);

    /** The latest version of each offer, most recently ingested first. */
    List<OfferVersion> latestPerOffer(int limit);

    void attachAuditJob(ExternalId offerId, int version, UUID jobId);

    /*
     * The writes below take the claim of the job doing them (as returned by JobQueue.claimNext). Each applies
     * in one statement only while that job is still RUNNING under the claim and the field is still empty, so
     * an attempt that lost its claim (requeued as stale, or failed meanwhile) cannot store anything, and of
     * two attempts the first result stays.
     */

    /** Links the optimization job to the version; returns true when attached. */
    boolean attachOptimizationJob(ExternalId offerId, int version, UUID jobId, Job claim);

    /** Stores the audit; returns true when stored. */
    boolean saveAudit(ExternalId offerId, int version, OfferStepResult<OfferAudit> audit, Job claim);

    /** Stores the optimization hints; returns true when stored. */
    boolean saveOptimization(ExternalId offerId, int version, OfferStepResult<OfferOptimization> optimization,
            Job claim);

    Optional<ImageBlob> findImage(String sha256);
}
