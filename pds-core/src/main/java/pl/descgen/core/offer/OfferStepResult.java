package pl.descgen.core.offer;

import java.time.Instant;
import java.util.List;

/**
 * The outcome of one analysis step, with what produced it.
 *
 * @param model        model name
 * @param modelVersion version of the model's configuration when the step ran
 * @param prompt prompt label, e.g. {@code default-offer_audit@2}
 * @param at     when the step finished
 * @param checks the service's own checks of the answer: mismatched scores, titles or descriptions breaking
 *               Allegro rules; empty when everything passed
 * @param <T>    {@link OfferAudit} or {@link OfferOptimization}
 * @param answer the model's answer
 */
public record OfferStepResult<T>(T answer, String model, int modelVersion, String prompt, Instant at,
        List<String> checks) {

    public OfferStepResult {
        checks = List.copyOf(checks);
    }
}
