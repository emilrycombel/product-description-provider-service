package pl.descgen.core.port.in;

import java.util.List;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.offer.OfferSubmission;
import pl.descgen.core.offer.OfferSubmissionResult;
import pl.descgen.core.offer.OfferView;

/** Auditing existing Allegro offers and proposing improvements. */
public interface OfferUseCases {

    /**
     * Ingests an offer as a new version and starts its analysis: the audit, then the optimization hints.
     * When the content equals the latest version's and that version's analysis has not failed, nothing is
     * stored or started unless {@code force} is set; a forced resend becomes a new version with the same
     * content, so it can be analysed with other models or prompts. While an analysis of the offer is
     * running, a new one is refused.
     */
    OfferSubmissionResult submit(OfferSubmission submission);

    /**
     * Analyses the latest version's content again as a new version, e.g. with other models or after a prompt
     * change. The content is copied as stored, including the linked product's data version; resending the
     * offer with {@code force} instead uses the product's latest data.
     */
    OfferSubmissionResult reanalyse(ExternalId offerId, ModelSelection models);

    OfferView latest(ExternalId offerId);

    OfferView version(ExternalId offerId, int version);

    /** Every version, newest first. */
    List<OfferView> versions(ExternalId offerId);

    /** The latest version of each offer, most recently ingested first. */
    List<OfferView> offers(int limit);

    /** An inline image of a version, by gallery position. */
    ImageBlob image(ExternalId offerId, int version, int position);
}
