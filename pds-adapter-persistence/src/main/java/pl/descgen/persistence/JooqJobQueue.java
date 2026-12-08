package pl.descgen.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.jooq.Record;
import org.jooq.impl.DSL;
import org.jooq.exception.DataAccessException;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobError;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobStatus;
import pl.descgen.core.job.JobType;
import pl.descgen.core.port.out.JobQueue;

/**
 * Job queue in PostgreSQL. Claims use {@code FOR UPDATE SKIP LOCKED}, so several instances can
 * poll the same table; a partial unique index keeps one active job per product and type.
 */
public final class JooqJobQueue implements JobQueue {

    private static final List<String> ACTIVE = List.of(JobStatus.QUEUED.name(), JobStatus.RUNNING.name());

    private final DSLContext dsl;
    private final PersistenceJson json = new PersistenceJson();

    public JooqJobQueue(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public void enqueue(Job job) {
        insert(dsl, job);
    }

    @Override
    public boolean enqueueUnderClaim(Job job, Job claim) {
        return dsl.transactionResult(configuration -> {
            DSLContext tx = DSL.using(configuration);
            // the share lock holds the claim until this transaction commits
            if (tx.selectOne().from(Db.Job.T).where(heldBy(claim)).forShare().fetchOptional().isEmpty()) {
                return false;
            }
            insert(tx, job);
            return true;
        });
    }

    private void insert(DSLContext ctx, Job job) {
        try {
            ctx.insertInto(Db.Job.T)
                    .set(Db.Job.ID, job.id())
                    .set(Db.Job.TYPE, job.type().name())
                    .set(Db.Job.EXTERNAL_ID, job.externalId() == null ? null : job.externalId().value())
                    .set(Db.Job.REQUEST_HASH, job.requestHash())
                    .set(Db.Job.STATUS, job.status().name())
                    .set(Db.Job.REQUEST, json.write(job.request()))
                    .set(Db.Job.ATTEMPTS, job.attempts())
                    .set(Db.Job.RUN_AFTER, Sql.ts(job.runAfter()))
                    .set(Db.Job.CREATED_AT, Sql.ts(job.createdAt()))
                    .execute();
        } catch (DataAccessException e) {
            if (Sql.isUniqueViolation(e)) {
                throw new ConflictException("JOB_ALREADY_RUNNING", "a " + job.type() + " job is already active",
                        findActive(job.externalId(), job.type()).map(j -> j.id().toString()).orElse(null), e);
            }
            throw e;
        }
    }

    @Override
    public Optional<Job> findActive(@Nullable ExternalId externalId, JobType type) {
        return dsl.select().from(Db.Job.T)
                .where(product(externalId)).and(Db.Job.TYPE.eq(type.name())).and(Db.Job.STATUS.in(ACTIVE))
                .limit(1)
                .fetchOptional(this::toJob);
    }

    @Override
    public Optional<Job> findSucceeded(@Nullable ExternalId externalId, JobType type, String requestHash) {
        return dsl.select().from(Db.Job.T)
                .where(product(externalId)).and(Db.Job.TYPE.eq(type.name()))
                .and(Db.Job.REQUEST_HASH.eq(requestHash)).and(Db.Job.STATUS.eq(JobStatus.SUCCEEDED.name()))
                .orderBy(Db.Job.FINISHED_AT.desc()).limit(1)
                .fetchOptional(this::toJob);
    }

    @Override
    public Optional<Job> claimNext(Instant now) {
        // one transaction: the row lock taken by the UPDATE lasts until the read, so no requeue and
        // reclaim can slip in between and hand this worker another attempt's number
        return dsl.transactionResult(cfg -> claimIn(DSL.using(cfg), now));
    }

    private Optional<Job> claimIn(DSLContext tx, Instant now) {
        return tx.update(Db.Job.T)
                .set(Db.Job.STATUS, JobStatus.RUNNING.name())
                .set(Db.Job.ATTEMPTS, Db.Job.ATTEMPTS.plus(1))
                .set(Db.Job.STARTED_AT, Sql.ts(now))
                .where(Db.Job.ID.eq(DSL.select(Db.Job.ID).from(Db.Job.T)
                        .where(Db.Job.STATUS.eq(JobStatus.QUEUED.name()))
                        .and(Db.Job.RUN_AFTER.le(Sql.ts(now)))
                        .orderBy(Db.Job.RUN_AFTER, Db.Job.CREATED_AT)
                        .limit(1)
                        .forUpdate().skipLocked()))
                .returning(Db.Job.ID)
                .fetchOptional(Db.Job.ID)
                // the hand-declared table has no field list, so the full row is read back by id
                .flatMap(id -> tx.select().from(Db.Job.T).where(Db.Job.ID.eq(id)).fetchOptional(this::toJob));
    }

    @Override
    public boolean succeed(Job claim, String resultRef, Instant now) {
        return dsl.update(Db.Job.T)
                .set(Db.Job.STATUS, JobStatus.SUCCEEDED.name())
                .set(Db.Job.RESULT_REF, resultRef)
                .set(Db.Job.ERROR, (JSONB) null)
                .set(Db.Job.FINISHED_AT, Sql.ts(now))
                .where(heldBy(claim))
                .execute() == 1;
    }

    @Override
    public boolean retry(Job claim, JobError error, Instant runAfter) {
        return dsl.update(Db.Job.T)
                .set(Db.Job.STATUS, JobStatus.QUEUED.name())
                .set(Db.Job.ERROR, json.write(error))
                .set(Db.Job.RUN_AFTER, Sql.ts(runAfter))
                .where(heldBy(claim))
                .execute() == 1;
    }

    @Override
    public boolean fail(Job claim, JobError error, Instant now) {
        return dsl.update(Db.Job.T)
                .set(Db.Job.STATUS, JobStatus.FAILED.name())
                .set(Db.Job.ERROR, json.write(error))
                .set(Db.Job.FINISHED_AT, Sql.ts(now))
                .where(heldBy(claim))
                .execute() == 1;
    }

    /** Still running under this claim: a requeued and reclaimed job has a higher attempt number. */
    static Condition heldBy(Job claim) {
        return Db.Job.ID.eq(claim.id())
                .and(Db.Job.STATUS.eq(JobStatus.RUNNING.name()))
                .and(Db.Job.ATTEMPTS.eq(claim.attempts()));
    }

    @Override
    public int requeueStale(Instant staleBefore) {
        return dsl.update(Db.Job.T)
                .set(Db.Job.STATUS, JobStatus.QUEUED.name())
                .set(Db.Job.RUN_AFTER, Sql.ts(staleBefore))
                .where(Db.Job.STATUS.eq(JobStatus.RUNNING.name()))
                .and(Db.Job.STARTED_AT.lt(Sql.ts(staleBefore)))
                .execute();
    }

    @Override
    public Optional<Job> find(UUID jobId) {
        return dsl.select().from(Db.Job.T).where(Db.Job.ID.eq(jobId)).fetchOptional(this::toJob);
    }

    @Override
    public List<Job> recent(int limit) {
        return dsl.select().from(Db.Job.T).orderBy(Db.Job.CREATED_AT.desc()).limit(limit).fetch(this::toJob);
    }

    private static Condition product(@Nullable ExternalId externalId) {
        return externalId == null ? Db.Job.EXTERNAL_ID.isNull() : Db.Job.EXTERNAL_ID.eq(externalId.value());
    }

    private Job toJob(Record r) {
        String externalId = r.get(Db.Job.EXTERNAL_ID);
        JSONB error = r.get(Db.Job.ERROR);
        return new Job(r.get(Db.Job.ID), JobType.valueOf(r.get(Db.Job.TYPE)),
                externalId == null ? null : ExternalId.of(externalId), r.get(Db.Job.REQUEST_HASH),
                JobStatus.valueOf(r.get(Db.Job.STATUS)), json.read(r.get(Db.Job.REQUEST), JobRequest.class),
                r.get(Db.Job.RESULT_REF), error == null ? null : json.read(error, JobError.class),
                r.get(Db.Job.ATTEMPTS), Sql.instant(r.get(Db.Job.RUN_AFTER)), Sql.instant(r.get(Db.Job.CREATED_AT)),
                Sql.instantOrNull(r.get(Db.Job.FINISHED_AT)));
    }
}
