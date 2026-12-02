package pl.descgen.persistence;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.impl.DSL;
import org.jooq.exception.DataAccessException;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.description.Description;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.description.DescriptionSummary;
import pl.descgen.core.description.GenerationInfo;
import pl.descgen.core.description.Gpsr;
import pl.descgen.core.port.out.DescriptionRepository;
import pl.descgen.core.port.out.TemplateRepository;
import pl.descgen.core.template.CollectionTemplate;

/** Descriptions and collection templates. */
public final class JooqDescriptionRepositories implements DescriptionRepository, TemplateRepository {

    private final DSLContext dsl;
    private final PersistenceJson json = new PersistenceJson();

    public JooqDescriptionRepositories(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public int nextVersion(ExternalId externalId) {
        Integer max = dsl.select(DSL.max(Db.Description.VERSION)).from(Db.Description.T)
                .where(Db.Description.EXTERNAL_ID.eq(externalId.value()))
                .fetchOne(0, Integer.class);
        return max == null ? 1 : max + 1;
    }

    @Override
    public void save(Description d) {
        try {
            dsl.insertInto(Db.Description.T)
                    .set(Db.Description.ID, d.id())
                    .set(Db.Description.EXTERNAL_ID, d.externalId().value())
                    .set(Db.Description.VERSION, d.version())
                    .set(Db.Description.LANGUAGE, d.language())
                    .set(Db.Description.STRUCTURED_DATA_ID, d.structuredDataId())
                    .set(Db.Description.STRUCTURED_DATA_VERSION, d.structuredDataVersion())
                    .set(Db.Description.STRUCTURED_DATA_HASH, d.structuredDataHash())
                    .set(Db.Description.PROMPT_VERSION_ID, d.promptVersionId())
                    .set(Db.Description.PROMPT_LABEL, d.promptLabel())
                    .set(Db.Description.TEMPLATE_ID, d.templateId())
                    .set(Db.Description.TITLE, d.title())
                    .set(Db.Description.SECTIONS, json.write(d.sections()))
                    .set(Db.Description.GPSR, json.write(d.gpsr()))
                    .set(Db.Description.WARNINGS, json.write(d.warnings()))
                    .set(Db.Description.GENERATION, json.write(d.generation()))
                    .set(Db.Description.CREATED_AT, Sql.ts(d.createdAt()))
                    .execute();
        } catch (DataAccessException e) {
            if (Sql.isUniqueViolation(e)) {
                throw new ConflictException("VERSION_CLASH", "description v" + d.version() + " of " + d.externalId()
                        + " was written concurrently; retry", d.externalId().value(), e);
            }
            throw e;
        }
    }

    @Override
    public Optional<Description> findLatest(ExternalId externalId) {
        return dsl.select().from(Db.Description.T).where(Db.Description.EXTERNAL_ID.eq(externalId.value()))
                .orderBy(Db.Description.VERSION.desc()).limit(1)
                .fetchOptional(this::toDescription);
    }

    @Override
    public Optional<Description> findVersion(ExternalId externalId, int version) {
        return dsl.select().from(Db.Description.T)
                .where(Db.Description.EXTERNAL_ID.eq(externalId.value()).and(Db.Description.VERSION.eq(version)))
                .fetchOptional(this::toDescription);
    }

    @Override
    public List<DescriptionSummary> versions(ExternalId externalId) {
        return dsl.select(Db.Description.VERSION, Db.Description.CREATED_AT, Db.Description.TITLE,
                        Db.Description.LANGUAGE, Db.Description.STRUCTURED_DATA_VERSION, Db.Description.PROMPT_LABEL,
                        Db.Description.TEMPLATE_ID)
                .from(Db.Description.T).where(Db.Description.EXTERNAL_ID.eq(externalId.value()))
                .orderBy(Db.Description.VERSION.desc())
                .fetch(r -> new DescriptionSummary(r.value1(), Sql.instant(r.value2()), r.value3(), r.value4(),
                        r.value5(), r.value6(), r.value7()));
    }

    private Description toDescription(Record r) {
        return new Description(r.get(Db.Description.ID), ExternalId.of(r.get(Db.Description.EXTERNAL_ID)),
                r.get(Db.Description.VERSION), r.get(Db.Description.LANGUAGE),
                r.get(Db.Description.STRUCTURED_DATA_ID), r.get(Db.Description.STRUCTURED_DATA_VERSION),
                r.get(Db.Description.STRUCTURED_DATA_HASH), r.get(Db.Description.PROMPT_VERSION_ID),
                r.get(Db.Description.PROMPT_LABEL), r.get(Db.Description.TEMPLATE_ID), r.get(Db.Description.TITLE),
                json.readList(r.get(Db.Description.SECTIONS), DescriptionSection.class),
                json.read(r.get(Db.Description.GPSR), Gpsr.class),
                json.readList(r.get(Db.Description.WARNINGS), String.class),
                json.read(r.get(Db.Description.GENERATION), GenerationInfo.class),
                Sql.instant(r.get(Db.Description.CREATED_AT)));
    }

    @Override
    public Optional<CollectionTemplate> findActive(String fingerprint) {
        return dsl.select().from(Db.Template.T)
                .where(Db.Template.FINGERPRINT.eq(fingerprint).and(Db.Template.RETIRED.isFalse()))
                .orderBy(Db.Template.VERSION.desc()).limit(1)
                .fetchOptional(this::toTemplate);
    }

    @Override
    public int nextVersion(String fingerprint) {
        Integer max = dsl.select(DSL.max(Db.Template.VERSION)).from(Db.Template.T)
                .where(Db.Template.FINGERPRINT.eq(fingerprint))
                .fetchOne(0, Integer.class);
        return max == null ? 1 : max + 1;
    }

    @Override
    public void save(CollectionTemplate t) {
        dsl.insertInto(Db.Template.T)
                .set(Db.Template.ID, t.id())
                .set(Db.Template.FINGERPRINT, t.fingerprint())
                .set(Db.Template.VERSION, t.version())
                .set(Db.Template.CATEGORY_ID, t.categoryId().value())
                .set(Db.Template.PROMPT_VERSION_ID, t.promptVersionId())
                .set(Db.Template.TITLE_TEMPLATE, t.titleTemplate())
                .set(Db.Template.SECTIONS, json.write(t.sections()))
                .set(Db.Template.GPSR, json.write(t.gpsr()))
                .set(Db.Template.PLACEHOLDER_KEYS, t.placeholderKeys().stream().sorted().toArray(String[]::new))
                .set(Db.Template.SOURCE_DESCRIPTION_ID, t.sourceDescriptionId())
                .set(Db.Template.RETIRED, t.retired())
                .set(Db.Template.CREATED_AT, Sql.ts(t.createdAt()))
                .onConflict(Db.Template.ID)
                .doUpdate().set(Db.Template.RETIRED, t.retired())
                .execute();
    }

    @Override
    public Optional<CollectionTemplate> find(UUID id) {
        return dsl.select().from(Db.Template.T).where(Db.Template.ID.eq(id)).fetchOptional(this::toTemplate);
    }

    @Override
    public List<CollectionTemplate> list(int limit, int offset) {
        return dsl.select().from(Db.Template.T)
                .orderBy(Db.Template.CREATED_AT.desc(), Db.Template.ID)
                .limit(limit).offset(offset)
                .fetch(this::toTemplate);
    }

    private CollectionTemplate toTemplate(Record r) {
        return new CollectionTemplate(r.get(Db.Template.ID), r.get(Db.Template.FINGERPRINT),
                r.get(Db.Template.VERSION), CategoryId.of(r.get(Db.Template.CATEGORY_ID)),
                r.get(Db.Template.PROMPT_VERSION_ID), r.get(Db.Template.TITLE_TEMPLATE),
                json.readList(r.get(Db.Template.SECTIONS), DescriptionSection.class),
                json.read(r.get(Db.Template.GPSR), Gpsr.class),
                Set.of(r.get(Db.Template.PLACEHOLDER_KEYS)), r.get(Db.Template.SOURCE_DESCRIPTION_ID),
                r.get(Db.Template.RETIRED), Sql.instant(r.get(Db.Template.CREATED_AT)));
    }
}
