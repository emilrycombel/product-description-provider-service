package pl.descgen.core.offer;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ExternalId;

/**
 * Answer to a submission.
 *
 * @param offerId   offer
 * @param version   the new version, or the existing one when nothing changed
 * @param jobId     the job working on it, or null when its analysis has finished
 * @param unchanged true when the content equals the latest version's and no analysis was started
 * @param status    analysis state of that version
 */
public record OfferSubmissionResult(ExternalId offerId, int version, @Nullable UUID jobId, boolean unchanged,
        OfferStatus status) {
}
