package pl.descgen.core.offer;

import org.jspecify.annotations.Nullable;
import pl.descgen.core.job.JobError;

/**
 * A version with where its analysis stands.
 *
 * @param version the version
 * @param status  analysis state
 * @param error   why a step failed, when status is FAILED
 */
public record OfferView(OfferVersion version, OfferStatus status, @Nullable JobError error) {
}
