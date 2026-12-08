package pl.descgen.core.offer;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.llm.ModelSelection;

/**
 * One ingestion of an offer and its analysis. Versions are immutable apart from the analysis, which the
 * audit and optimization steps fill in.
 *
 * @param id                identifier
 * @param offerId           Allegro offer id
 * @param version           1, 2, ... per offer
 * @param contentHash       {@link OfferContent#hash()}
 * @param content           what was ingested
 * @param models            model overrides for the analysis
 * @param forced            content equal to the previous version's: a forced resend or a re-analysis
 * @param createdAt         ingestion time
 * @param auditJobId        audit job, once submitted
 * @param optimizationJobId optimization job, once submitted
 * @param audit             audit result, once done
 * @param optimization      optimization result, once done
 */
public record OfferVersion(
        UUID id,
        ExternalId offerId,
        int version,
        String contentHash,
        OfferContent content,
        ModelSelection models,
        boolean forced,
        Instant createdAt,
        @Nullable UUID auditJobId,
        @Nullable UUID optimizationJobId,
        @Nullable OfferStepResult<OfferAudit> audit,
        @Nullable OfferStepResult<OfferOptimization> optimization) {

    public static OfferVersion ingested(UUID id, ExternalId offerId, int version, OfferContent content,
            ModelSelection models, boolean forced, Instant createdAt) {
        return new OfferVersion(id, offerId, version, content.hash(), content, models, forced, createdAt, null, null,
                null, null);
    }
}
