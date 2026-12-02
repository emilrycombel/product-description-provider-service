package pl.descgen.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DSL;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.out.GalleryUrlRepository;
import pl.descgen.core.port.out.ProductRepository;
import pl.descgen.core.port.out.SourceBundleRepository;
import pl.descgen.core.port.out.StructuredDataRepository;
import pl.descgen.core.product.Conflict;
import pl.descgen.core.product.Fact;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.SourceBundle;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.product.StructuredDataSummary;
import tools.jackson.core.type.TypeReference;

/** Products, source bundles, structured data and gallery URLs. */
public final class JooqProductRepositories
        implements ProductRepository, SourceBundleRepository, StructuredDataRepository, GalleryUrlRepository {

    private final DSLContext dsl;
    private final PersistenceJson json = new PersistenceJson();

    public JooqProductRepositories(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public void ensureExists(ExternalId externalId, Instant now) {
        dsl.insertInto(Db.Product.T)
                .set(Db.Product.EXTERNAL_ID, externalId.value())
                .set(Db.Product.CREATED_AT, Sql.ts(now))
                .onConflictDoNothing()
                .execute();
    }

    @Override
    public boolean exists(ExternalId externalId) {
        return dsl.fetchExists(Db.Product.T, Db.Product.EXTERNAL_ID.eq(externalId.value()));
    }

    @Override
    public void save(UUID id, ExternalId externalId, List<SourceBundle> sources, String requestHash,
            Instant receivedAt) {
        dsl.insertInto(Db.SourceBundle.T)
                .set(Db.SourceBundle.ID, id)
                .set(Db.SourceBundle.EXTERNAL_ID, externalId.value())
                .set(Db.SourceBundle.REQUEST_HASH, requestHash)
                .set(Db.SourceBundle.PAYLOAD, json.write(sources))
                .set(Db.SourceBundle.RECEIVED_AT, Sql.ts(receivedAt))
                .execute();
    }

    @Override
    public List<SourceBundle> find(UUID id) {
        return dsl.select(Db.SourceBundle.PAYLOAD).from(Db.SourceBundle.T).where(Db.SourceBundle.ID.eq(id))
                .fetchOptional(Db.SourceBundle.PAYLOAD)
                .map(payload -> json.readList(payload, SourceBundle.class))
                .orElse(List.of());
    }

    @Override
    public int nextVersion(ExternalId externalId) {
        Integer max = dsl.select(org.jooq.impl.DSL.max(Db.Structured.VERSION)).from(Db.Structured.T)
                .where(Db.Structured.EXTERNAL_ID.eq(externalId.value()))
                .fetchOne(0, Integer.class);
        return max == null ? 1 : max + 1;
    }

    @Override
    public void save(StructuredData data) {
        try {
            dsl.insertInto(Db.Structured.T)
                    .set(Db.Structured.ID, data.id())
                    .set(Db.Structured.EXTERNAL_ID, data.externalId().value())
                    .set(Db.Structured.VERSION, data.version())
                    .set(Db.Structured.SOURCE_BUNDLE_ID, data.sourceBundleId())
                    .set(Db.Structured.CATEGORY_ID, data.categoryId() == null ? null : data.categoryId().value())
                    .set(Db.Structured.FACTS, json.write(data.facts()))
                    .set(Db.Structured.CONFLICTS, json.write(data.conflicts()))
                    .set(Db.Structured.IMAGES, json.write(data.images()))
                    .set(Db.Structured.WARNINGS, json.write(data.warnings()))
                    .set(Db.Structured.MODELS, json.write(data.models()))
                    .set(Db.Structured.CONTENT_HASH, data.contentHash())
                    .set(Db.Structured.CREATED_AT, Sql.ts(data.createdAt()))
                    .execute();
        } catch (DataAccessException e) {
            if (Sql.isUniqueViolation(e)) {
                throw new ConflictException("VERSION_CLASH", "structured data v" + data.version() + " of "
                        + data.externalId() + " was written concurrently; retry", data.externalId().value(), e);
            }
            throw e;
        }
    }

    @Override
    public Optional<StructuredData> findLatest(ExternalId externalId) {
        return dsl.select().from(Db.Structured.T).where(Db.Structured.EXTERNAL_ID.eq(externalId.value()))
                .orderBy(Db.Structured.VERSION.desc()).limit(1)
                .fetchOptional(this::toStructuredData);
    }

    @Override
    public Optional<StructuredData> findVersion(ExternalId externalId, int version) {
        return dsl.select().from(Db.Structured.T)
                .where(Db.Structured.EXTERNAL_ID.eq(externalId.value()).and(Db.Structured.VERSION.eq(version)))
                .fetchOptional(this::toStructuredData);
    }

    @Override
    public List<StructuredDataSummary> versions(ExternalId externalId) {
        var facts = DSL.field("jsonb_array_length({0})", Integer.class, Db.Structured.FACTS);
        var conflicts = DSL.field("jsonb_array_length({0})", Integer.class, Db.Structured.CONFLICTS);
        var warnings = DSL.field("jsonb_array_length({0})", Integer.class, Db.Structured.WARNINGS);
        return dsl.select(Db.Structured.VERSION, Db.Structured.CREATED_AT, Db.Structured.CATEGORY_ID, facts,
                        conflicts, warnings)
                .from(Db.Structured.T).where(Db.Structured.EXTERNAL_ID.eq(externalId.value()))
                .orderBy(Db.Structured.VERSION.desc())
                .fetch(r -> {
                    String category = r.value3();
                    return new StructuredDataSummary(r.value1(), Sql.instant(r.value2()),
                            category == null ? null : CategoryId.of(category), r.value4(), r.value5(), r.value6());
                });
    }

    @Override
    public Optional<StructuredData> findById(UUID id) {
        return dsl.select().from(Db.Structured.T).where(Db.Structured.ID.eq(id))
                .fetchOptional(this::toStructuredData);
    }

    private StructuredData toStructuredData(Record r) {
        String category = r.get(Db.Structured.CATEGORY_ID);
        return new StructuredData(r.get(Db.Structured.ID), ExternalId.of(r.get(Db.Structured.EXTERNAL_ID)),
                r.get(Db.Structured.VERSION), r.get(Db.Structured.SOURCE_BUNDLE_ID),
                category == null ? null : CategoryId.of(category),
                json.readList(r.get(Db.Structured.FACTS), Fact.class),
                json.readList(r.get(Db.Structured.CONFLICTS), Conflict.class),
                json.readList(r.get(Db.Structured.IMAGES), ProductImage.class),
                json.readList(r.get(Db.Structured.WARNINGS), String.class),
                json.read(r.get(Db.Structured.MODELS), new TypeReference<Map<LlmStage, String>>() { }),
                Sql.instant(r.get(Db.Structured.CREATED_AT)));
    }

    @Override
    public void set(ExternalId externalId, String imageId, String galleryUrl) {
        dsl.insertInto(Db.Gallery.T)
                .set(Db.Gallery.EXTERNAL_ID, externalId.value())
                .set(Db.Gallery.IMAGE_ID, imageId)
                .set(Db.Gallery.URL, galleryUrl)
                .onConflict(Db.Gallery.EXTERNAL_ID, Db.Gallery.IMAGE_ID)
                .doUpdate().set(Db.Gallery.URL, galleryUrl)
                .execute();
    }

    @Override
    public Map<String, String> findAll(ExternalId externalId) {
        return dsl.select(Db.Gallery.IMAGE_ID, Db.Gallery.URL).from(Db.Gallery.T)
                .where(Db.Gallery.EXTERNAL_ID.eq(externalId.value()))
                .fetch().stream()
                .collect(Collectors.toUnmodifiableMap(r -> r.value1(), r -> r.value2()));
    }

    @Override
    public void replaceAll(ExternalId externalId, Map<String, String> galleryUrls) {
        dsl.transaction(configuration -> {
            DSLContext tx = DSL.using(configuration);
            tx.deleteFrom(Db.Gallery.T).where(Db.Gallery.EXTERNAL_ID.eq(externalId.value())).execute();
            galleryUrls.forEach((imageId, url) -> tx.insertInto(Db.Gallery.T)
                    .set(Db.Gallery.EXTERNAL_ID, externalId.value())
                    .set(Db.Gallery.IMAGE_ID, imageId)
                    .set(Db.Gallery.URL, url)
                    .execute());
        });
    }
}
