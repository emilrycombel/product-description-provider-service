package pl.descgen.core.offer;

import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.RawJson;

/**
 * The audit model's answer: the whole JSON as returned, and the scores the service reads from it.
 *
 * @param result            the answer, as returned
 * @param qualityScore      overall listing score, 0 to 100
 * @param titleScore        title score
 * @param descriptionScore  description score
 * @param galleryScore      gallery score; null unless every image was inspected
 * @param classification    GOOD, MINOR, NEEDS_IMPROVEMENT or REWRITE
 * @param recommendedAction what the auditor recommends, e.g. KEEP or IMPROVE_TITLE
 * @param scoreScope        FULL_LISTING or TEXT_ONLY
 */
public record OfferAudit(
        RawJson result,
        int qualityScore,
        @Nullable Integer titleScore,
        @Nullable Integer descriptionScore,
        @Nullable Integer galleryScore,
        String classification,
        String recommendedAction,
        @Nullable String scoreScope) {
}
