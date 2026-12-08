package pl.descgen.core.port.out;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferStepResult;
import pl.descgen.core.offer.OfferVersion;

/** Offer versions with their analyses, and the inline images they refer to. */
public interface OfferRepository {

    /** Stores a new version; an existing (offer, version) raises a ConflictException. */
    void insert(OfferVersion version);

    Optional<OfferVersion> findLatest(ExternalId offerId);

    Optional<OfferVersion> findVersion(ExternalId offerId, int version);

    /** Every version of the offer, newest first. */
    List<OfferVersion> versions(ExternalId offerId);

    /** The latest version of each offer, most recently ingested first. */
    List<OfferVersion> latestPerOffer(int limit);

    void attachAuditJob(ExternalId offerId, int version, UUID jobId);

    void attachOptimizationJob(ExternalId offerId, int version, UUID jobId);

    /**
     * Stores the audit unless the version already has one, in one atomic step: of two attempts of the same
     * job (a stale one and its retry), the first to finish wins and the other cannot overwrite it.
     *
     * @return true when stored
     */
    boolean saveAudit(ExternalId offerId, int version, OfferStepResult<OfferAudit> audit);

    /** Stores the optimization unless the version already has one, as {@link #saveAudit} does. */
    boolean saveOptimization(ExternalId offerId, int version, OfferStepResult<OfferOptimization> optimization);

    /** Stores inline image bytes under their SHA-256; storing the same bytes again changes nothing. */
    void saveImage(String sha256, ImageBlob image);

    Optional<ImageBlob> findImage(String sha256);
}
