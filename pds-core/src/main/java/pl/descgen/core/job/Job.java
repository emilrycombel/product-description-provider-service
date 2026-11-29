package pl.descgen.core.job;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ExternalId;

/**
 * A unit of background work.
 *
 * @param id          identifier
 * @param type        kind
 * @param externalId  product, null for product-independent jobs
 * @param requestHash SHA-256 of the request, for idempotency
 * @param status      state
 * @param request     payload
 * @param resultRef   API path of the result, once succeeded
 * @param error       last error
 * @param attempts    executions started
 * @param runAfter    earliest next execution
 * @param createdAt   creation time
 * @param finishedAt  completion time
 */
public record Job(UUID id, JobType type, @Nullable ExternalId externalId, String requestHash, JobStatus status,
        JobRequest request, @Nullable String resultRef, @Nullable JobError error, int attempts, Instant runAfter,
        Instant createdAt, @Nullable Instant finishedAt) {

    public static Job queued(UUID id, JobType type, @Nullable ExternalId externalId, String requestHash,
            JobRequest request, Instant now) {
        return new Job(id, type, externalId, requestHash, JobStatus.QUEUED, request, null, null, 0, now, now, null);
    }
}
