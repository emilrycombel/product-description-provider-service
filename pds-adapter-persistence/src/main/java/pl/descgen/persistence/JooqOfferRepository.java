package pl.descgen.persistence;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.jooq.Record;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DSL;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.job.Job;
import pl.descgen.core.llm.ModelSelection;
import pl.descgen.core.offer.OfferAudit;
import pl.descgen.core.offer.OfferContent;
import pl.descgen.core.offer.OfferOptimization;
import pl.descgen.core.offer.OfferStepResult;
import pl.descgen.core.offer.OfferVersion;
import pl.descgen.core.port.out.OfferRepository;
import tools.jackson.core.type.TypeReference;

/** Offer versions with their analyses, and inline offer images, in PostgreSQL. */
public final class JooqOfferRepository implements OfferRepository {

    private static final TypeReference<OfferStepResult<OfferAudit>> AUDIT = new TypeReference<>() { };
    private static final TypeReference<OfferStepResult<OfferOptimization>> OPTIMIZATION = new TypeReference<>() { };

    private final DSLContext dsl;
    private final PersistenceJson json = new PersistenceJson();

    public JooqOfferRepository(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public void insert(OfferVersion v, Map<String, ImageBlob> inlineImages) {
        try {
            dsl.transaction(configuration -> {
                DSLContext tx = DSL.using(configuration);
                inlineImages.forEach((sha256, image) -> tx.insertInto(Db.OfferImage.T)
                        .set(Db.OfferImage.SHA256, sha256)
                        .set(Db.OfferImage.MEDIA_TYPE, image.mediaType())
                        .set(Db.OfferImage.BYTES, image.bytes())
                        .onConflict(Db.OfferImage.SHA256).doNothing()
                        .execute());
                insertVersion(tx, v);
            });
        } catch (DataAccessException e) {
            if (Sql.isUniqueViolation(e)) {
                throw new ConflictException("VERSION_CLASH", "offer " + v.offerId() + " v" + v.version()
                        + " was written concurrently; send it again", v.offerId().value(), e);
            }
            throw e;
        }
    }

    private void insertVersion(DSLContext tx, OfferVersion v) {
        OfferStepResult<OfferAudit> audit = v.audit();
        OfferStepResult<OfferOptimization> optimization = v.optimization();
        tx.insertInto(Db.OfferVersion.T)
                .set(Db.OfferVersion.ID, v.id())
                .set(Db.OfferVersion.OFFER_ID, v.offerId().value())
                .set(Db.OfferVersion.VERSION, v.version())
                .set(Db.OfferVersion.CONTENT_HASH, v.contentHash())
                .set(Db.OfferVersion.TITLE, v.content().title())
                .set(Db.OfferVersion.CONTENT, json.write(v.content()))
                .set(Db.OfferVersion.MODELS, json.write(v.models()))
                .set(Db.OfferVersion.FORCED, v.forced())
                .set(Db.OfferVersion.CREATED_AT, Sql.ts(v.createdAt()))
                .set(Db.OfferVersion.AUDIT_JOB_ID, v.auditJobId())
                .set(Db.OfferVersion.OPTIMIZATION_JOB_ID, v.optimizationJobId())
                .set(Db.OfferVersion.AUDIT, audit == null ? null : json.write(audit))
                .set(Db.OfferVersion.OPTIMIZATION, optimization == null ? null : json.write(optimization))
                .execute();
    }

    @Override
    public Optional<OfferVersion> findLatest(ExternalId offerId) {
        return dsl.select().from(Db.OfferVersion.T).where(Db.OfferVersion.OFFER_ID.eq(offerId.value()))
                .orderBy(Db.OfferVersion.VERSION.desc()).limit(1)
                .fetchOptional(this::toVersion);
    }

    @Override
    public Optional<OfferVersion> findVersion(ExternalId offerId, int version) {
        return dsl.select().from(Db.OfferVersion.T)
                .where(Db.OfferVersion.OFFER_ID.eq(offerId.value()).and(Db.OfferVersion.VERSION.eq(version)))
                .fetchOptional(this::toVersion);
    }

    @Override
    public List<OfferVersion> versions(ExternalId offerId) {
        return dsl.select().from(Db.OfferVersion.T).where(Db.OfferVersion.OFFER_ID.eq(offerId.value()))
                .orderBy(Db.OfferVersion.VERSION.desc())
                .fetch(this::toVersion);
    }

    @Override
    public List<OfferVersion> latestPerOffer(int limit) {
        var newest = dsl.select(Db.OfferVersion.OFFER_ID, DSL.max(Db.OfferVersion.VERSION).as("v"))
                .from(Db.OfferVersion.T).groupBy(Db.OfferVersion.OFFER_ID).asTable("newest");
        return dsl.select(Db.OfferVersion.T.fields()).from(Db.OfferVersion.T)
                .join(newest).on(Db.OfferVersion.OFFER_ID.eq(newest.field(Db.OfferVersion.OFFER_ID))
                        .and(Db.OfferVersion.VERSION.eq(newest.field("v", Integer.class))))
                .orderBy(Db.OfferVersion.CREATED_AT.desc(), Db.OfferVersion.OFFER_ID)
                .limit(limit)
                .fetch(this::toVersion);
    }

    @Override
    public void attachAuditJob(ExternalId offerId, int version, UUID jobId) {
        dsl.update(Db.OfferVersion.T).set(Db.OfferVersion.AUDIT_JOB_ID, jobId).where(key(offerId, version)).execute();
    }

    @Override
    public boolean attachOptimizationJob(ExternalId offerId, int version, UUID jobId, Job claim) {
        return dsl.update(Db.OfferVersion.T).set(Db.OfferVersion.OPTIMIZATION_JOB_ID, jobId)
                .where(key(offerId, version).and(Db.OfferVersion.OPTIMIZATION_JOB_ID.isNull()).and(held(claim)))
                .execute() == 1;
    }

    @Override
    public boolean saveAudit(ExternalId offerId, int version, OfferStepResult<OfferAudit> audit, Job claim) {
        return dsl.update(Db.OfferVersion.T).set(Db.OfferVersion.AUDIT, json.write(audit))
                .where(key(offerId, version).and(Db.OfferVersion.AUDIT.isNull()).and(held(claim)))
                .execute() == 1;
    }

    @Override
    public boolean saveOptimization(ExternalId offerId, int version,
            OfferStepResult<OfferOptimization> optimization, Job claim) {
        return dsl.update(Db.OfferVersion.T).set(Db.OfferVersion.OPTIMIZATION, json.write(optimization))
                .where(key(offerId, version).and(Db.OfferVersion.OPTIMIZATION.isNull()).and(held(claim)))
                .execute() == 1;
    }

    /**
     * The job still runs under this claim, checked in the same statement as the write it guards. The job row
     * is share-locked until the write commits, so a concurrent requeue or failure of the claim waits for it,
     * or, if it committed first, makes this check see the claim gone.
     */
    private static Condition held(Job claim) {
        return DSL.exists(DSL.selectOne().from(Db.Job.T).where(JooqJobQueue.heldBy(claim)).forShare());
    }

    private static Condition key(ExternalId offerId, int version) {
        return Db.OfferVersion.OFFER_ID.eq(offerId.value()).and(Db.OfferVersion.VERSION.eq(version));
    }

    @Override
    public Optional<ImageBlob> findImage(String sha256) {
        return dsl.select(Db.OfferImage.BYTES, Db.OfferImage.MEDIA_TYPE).from(Db.OfferImage.T)
                .where(Db.OfferImage.SHA256.eq(sha256))
                .fetchOptional(r -> new ImageBlob(r.value1(), r.value2()));
    }

    private OfferVersion toVersion(Record r) {
        JSONB audit = r.get(Db.OfferVersion.AUDIT);
        JSONB optimization = r.get(Db.OfferVersion.OPTIMIZATION);
        return new OfferVersion(r.get(Db.OfferVersion.ID), ExternalId.of(r.get(Db.OfferVersion.OFFER_ID)),
                r.get(Db.OfferVersion.VERSION), r.get(Db.OfferVersion.CONTENT_HASH),
                json.read(r.get(Db.OfferVersion.CONTENT), OfferContent.class),
                json.read(r.get(Db.OfferVersion.MODELS), ModelSelection.class), r.get(Db.OfferVersion.FORCED),
                Sql.instant(r.get(Db.OfferVersion.CREATED_AT)), r.get(Db.OfferVersion.AUDIT_JOB_ID),
                r.get(Db.OfferVersion.OPTIMIZATION_JOB_ID), readOrNull(audit, AUDIT),
                readOrNull(optimization, OPTIMIZATION));
    }

    private <T> @Nullable T readOrNull(@Nullable JSONB value, TypeReference<T> type) {
        return value == null ? null : json.read(value, type);
    }
}
