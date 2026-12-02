package pl.descgen.persistence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.jooq.DSLContext;
import org.jooq.Record1;
import org.jooq.Record;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DSL;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.category.CategoryNode;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.out.CategoryMemory;
import pl.descgen.core.port.out.CategoryRepository;
import pl.descgen.core.port.out.PromptRepository;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptVersion;

/** Categories, variant keys, category memory, prompts and prompt assignments. */
public final class JooqCatalogRepositories implements CategoryRepository, CategoryMemory, PromptRepository {

    static final int MAX_CHAIN_DEPTH = 32;
    /** Advisory lock key serialising category edits and imports ("PDS-CATS" in ASCII). */
    static final long CATEGORY_TREE_LOCK = 0x5044_532D_4341_5453L;

    /** The transaction of the category edit running on this thread, if any; see {@link #exclusively}. */
    private static final ThreadLocal<@Nullable DSLContext> EDIT = new ThreadLocal<>();

    private final DSLContext dsl;

    public JooqCatalogRepositories(DSLContext dsl) {
        this.dsl = dsl;
    }

    // ---- categories ----

    /** The transaction of the edit running on this thread under {@link #exclusively}, else the shared context. */
    private DSLContext ctx() {
        DSLContext locked = EDIT.get();
        return locked == null ? dsl : locked;
    }

    @Override
    public <T> T exclusively(Supplier<T> work) {
        if (EDIT.get() != null) {
            return work.get();
        }
        return dsl.transactionResult(cfg -> {
            DSLContext tx = DSL.using(cfg);
            lockTree(tx);
            EDIT.set(tx);
            try {
                return work.get();
            } finally {
                EDIT.remove();
            }
        });
    }

    /** Waits for the category-tree lock, held until the transaction ends; edits and imports take it. */
    private static void lockTree(DSLContext tx) {
        tx.execute("select pg_advisory_xact_lock(?)", CATEGORY_TREE_LOCK);
    }

    @Override
    public Optional<Category> find(CategoryId id) {
        return ctx().select().from(Db.Category.T).where(Db.Category.ID.eq(id.value()))
                .fetchOptional(JooqCatalogRepositories::toCategory);
    }

    @Override
    public List<CategoryId> chain(CategoryId id) {
        List<CategoryId> out = new ArrayList<>();
        @Nullable String current = id.value();
        while (current != null && out.size() < MAX_CHAIN_DEPTH) {
            Optional<Record1<String>> row = ctx().select(Db.Category.PARENT_ID).from(Db.Category.T)
                    .where(Db.Category.ID.eq(current))
                    .fetchOptional();
            if (row.isEmpty()) {
                break;
            }
            out.add(CategoryId.of(current));
            current = row.get().value1();
        }
        return out;
    }

    @Override
    public List<Category> assignableLeaves() {
        return ctx().select().from(Db.Category.T)
                .where(Db.Category.LEAF.isTrue().and(Db.Category.RETIRED.isFalse()))
                .orderBy(Db.Category.PATH)
                .fetch(JooqCatalogRepositories::toCategory);
    }

    @Override
    public ImportStats replaceAll(List<Category> categories, Instant now) {
        return ctx().transactionResult(cfg -> {
            DSLContext tx = DSL.using(cfg);
            lockTree(tx);
            Map<CategoryId, Category> existing = new HashMap<>();
            tx.select().from(Db.Category.T).fetch(JooqCatalogRepositories::toCategory)
                    .forEach(c -> existing.put(c.id(), c));
            int inserted = 0;
            int updated = 0;
            for (Category c : categories) {
                Category before = existing.get(c.id());
                if (before == null) {
                    inserted++;
                } else if (!before.equals(c)) {
                    updated++;
                }
                String parent = c.parentId() == null ? null : c.parentId().value();
                tx.insertInto(Db.Category.T)
                        .set(Db.Category.ID, c.id().value())
                        .set(Db.Category.PARENT_ID, parent)
                        .set(Db.Category.NAME, c.name())
                        .set(Db.Category.PATH, c.path())
                        .set(Db.Category.LEAF, c.leaf())
                        .set(Db.Category.RETIRED, c.retired())
                        .set(Db.Category.IMPORTED_AT, Sql.ts(now))
                        .onConflict(Db.Category.ID).doUpdate()
                        .set(Db.Category.PARENT_ID, parent)
                        .set(Db.Category.NAME, c.name())
                        .set(Db.Category.PATH, c.path())
                        .set(Db.Category.LEAF, c.leaf())
                        .set(Db.Category.RETIRED, c.retired())
                        .set(Db.Category.IMPORTED_AT, Sql.ts(now))
                        .execute();
            }
            // by membership, not by timestamp: two imports at the same instant must still retire omissions
            // one array parameter, not one bind per id: Allegro dumps have tens of thousands of categories
            String[] imported = categories.stream().map(c -> c.id().value()).toArray(String[]::new);
            int retired = tx.update(Db.Category.T)
                    .set(Db.Category.RETIRED, true)
                    .where(Db.Category.RETIRED.isFalse())
                    .and(imported.length == 0 ? DSL.trueCondition() : Db.Category.ID.ne(DSL.all(imported)))
                    .execute();
            return new ImportStats(inserted, updated, retired);
        });
    }

    @Override
    public long count() {
        return ctx().fetchCount(Db.Category.T);
    }

    @Override
    public List<CategoryNode> children(@Nullable CategoryId parent) {
        var child = Db.Category.T.as("child");
        var childParent = DSL.field(DSL.name("child", "parent_id"), String.class);
        var count = DSL.field(DSL.selectCount().from(child).where(childParent.eq(Db.Category.ID)));
        return ctx().select(Db.Category.ID, Db.Category.PARENT_ID, Db.Category.NAME, Db.Category.PATH,
                        Db.Category.LEAF, Db.Category.RETIRED, count.as("children"))
                .from(Db.Category.T)
                .where(parent == null ? Db.Category.PARENT_ID.isNull() : Db.Category.PARENT_ID.eq(parent.value()))
                .orderBy(Db.Category.NAME, Db.Category.ID)
                .fetch(r -> new CategoryNode(toCategory(r), r.get("children", Integer.class)));
    }

    @Override
    public List<Category> descendants(CategoryId id) {
        var tree = DSL.name("tree");
        var treeId = DSL.field(DSL.name("tree", "id"), String.class);
        var below = DSL.withRecursive(tree.fields("id").as(
                        DSL.select(Db.Category.ID).from(Db.Category.T).where(Db.Category.PARENT_ID.eq(id.value()))
                                .unionAll(DSL.select(Db.Category.ID).from(Db.Category.T)
                                        .join(DSL.table(tree)).on(Db.Category.PARENT_ID.eq(treeId)))))
                .select(treeId).from(DSL.table(tree));
        return ctx().select().from(Db.Category.T).where(Db.Category.ID.in(below))
                .orderBy(Db.Category.PATH)
                .fetch(JooqCatalogRepositories::toCategory);
    }

    @Override
    public List<Category> all() {
        return ctx().select().from(Db.Category.T).orderBy(Db.Category.PATH)
                .fetch(JooqCatalogRepositories::toCategory);
    }

    @Override
    public void saveAll(List<Category> categories, Instant now) {
        ctx().transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            for (Category c : categories) {
                String parent = c.parentId() == null ? null : c.parentId().value();
                tx.insertInto(Db.Category.T)
                        .set(Db.Category.ID, c.id().value())
                        .set(Db.Category.PARENT_ID, parent)
                        .set(Db.Category.NAME, c.name())
                        .set(Db.Category.PATH, c.path())
                        .set(Db.Category.LEAF, c.leaf())
                        .set(Db.Category.RETIRED, c.retired())
                        .set(Db.Category.IMPORTED_AT, Sql.ts(now))
                        .onConflict(Db.Category.ID).doUpdate()
                        .set(Db.Category.PARENT_ID, parent)
                        .set(Db.Category.NAME, c.name())
                        .set(Db.Category.PATH, c.path())
                        .set(Db.Category.LEAF, c.leaf())
                        .set(Db.Category.RETIRED, c.retired())
                        .set(Db.Category.IMPORTED_AT, Sql.ts(now))
                        .execute();
            }
        });
    }

    @Override
    public Optional<Set<String>> findVariantKeys(CategoryId id) {
        return ctx().select(Db.VariantKeys.KEYS).from(Db.VariantKeys.T)
                .where(Db.VariantKeys.CATEGORY_ID.eq(id.value()))
                .fetchOptional(Db.VariantKeys.KEYS)
                .map(Set::of);
    }

    @Override
    public void setVariantKeys(CategoryId id, Set<String> keys) {
        String[] sorted = keys.stream().sorted().toArray(String[]::new);
        ctx().insertInto(Db.VariantKeys.T)
                .set(Db.VariantKeys.CATEGORY_ID, id.value())
                .set(Db.VariantKeys.KEYS, sorted)
                .onConflict(Db.VariantKeys.CATEGORY_ID).doUpdate().set(Db.VariantKeys.KEYS, sorted)
                .execute();
    }

    @Override
    public void clearVariantKeys(CategoryId id) {
        ctx().deleteFrom(Db.VariantKeys.T).where(Db.VariantKeys.CATEGORY_ID.eq(id.value())).execute();
    }

    private static Category toCategory(Record r) {
        String parent = r.get(Db.Category.PARENT_ID);
        return new Category(CategoryId.of(r.get(Db.Category.ID)), parent == null ? null : CategoryId.of(parent),
                r.get(Db.Category.NAME), r.get(Db.Category.PATH), r.get(Db.Category.LEAF),
                r.get(Db.Category.RETIRED));
    }

    // ---- category memory ----

    @Override
    public Optional<CategoryId> find(String identityKey) {
        return dsl.select(Db.Memory.CATEGORY_ID).from(Db.Memory.T).where(Db.Memory.IDENTITY_KEY.eq(identityKey))
                .fetchOptional(Db.Memory.CATEGORY_ID).map(CategoryId::of);
    }

    @Override
    public void remember(String identityKey, CategoryId categoryId) {
        dsl.insertInto(Db.Memory.T)
                .set(Db.Memory.IDENTITY_KEY, identityKey)
                .set(Db.Memory.CATEGORY_ID, categoryId.value())
                .onConflict(Db.Memory.IDENTITY_KEY).doUpdate()
                .set(Db.Memory.CATEGORY_ID, categoryId.value())
                .set(Db.Memory.UPDATED_AT, DSL.currentOffsetDateTime())
                .execute();
    }

    // ---- prompts ----

    @Override
    public List<Prompt> list() {
        return dsl.select().from(Db.Prompt.T).orderBy(Db.Prompt.NAME).fetch(JooqCatalogRepositories::toPrompt);
    }

    @Override
    public Optional<Prompt> findByName(String name) {
        return dsl.select().from(Db.Prompt.T).where(Db.Prompt.NAME.eq(name))
                .fetchOptional(JooqCatalogRepositories::toPrompt);
    }

    @Override
    public Optional<Prompt> findDefault(LlmStage stage) {
        return dsl.select().from(Db.Prompt.T)
                .where(Db.Prompt.STAGE.eq(stage.name()).and(Db.Prompt.IS_DEFAULT.isTrue()))
                .fetchOptional(JooqCatalogRepositories::toPrompt);
    }

    @Override
    public void save(Prompt prompt) {
        dsl.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            if (prompt.isDefault()) {
                tx.update(Db.Prompt.T).set(Db.Prompt.IS_DEFAULT, false)
                        .where(Db.Prompt.STAGE.eq(prompt.stage().name()).and(Db.Prompt.ID.ne(prompt.id())))
                        .execute();
            }
            tx.insertInto(Db.Prompt.T)
                    .set(Db.Prompt.ID, prompt.id())
                    .set(Db.Prompt.NAME, prompt.name())
                    .set(Db.Prompt.STAGE, prompt.stage().name())
                    .set(Db.Prompt.IS_DEFAULT, prompt.isDefault())
                    .onConflict(Db.Prompt.ID).doUpdate()
                    .set(Db.Prompt.IS_DEFAULT, prompt.isDefault())
                    .execute();
        });
    }

    @Override
    public Optional<PromptVersion> latestVersion(UUID promptId) {
        return versionQuery().where(Db.PromptVersion.PROMPT_ID.eq(promptId))
                .orderBy(Db.PromptVersion.VERSION.desc()).limit(1)
                .fetchOptional(JooqCatalogRepositories::toVersion);
    }

    @Override
    public Optional<PromptVersion> findVersion(UUID promptVersionId) {
        return versionQuery().where(Db.PromptVersion.ID.eq(promptVersionId))
                .fetchOptional(JooqCatalogRepositories::toVersion);
    }

    @Override
    public List<PromptVersion> versions(UUID promptId) {
        return versionQuery().where(Db.PromptVersion.PROMPT_ID.eq(promptId))
                .orderBy(Db.PromptVersion.VERSION)
                .fetch(JooqCatalogRepositories::toVersion);
    }

    private org.jooq.SelectOnConditionStep<Record> versionQuery() {
        return dsl.select().from(Db.PromptVersion.T).join(Db.Prompt.T)
                .on(Db.Prompt.ID.eq(Db.PromptVersion.PROMPT_ID));
    }

    @Override
    public void saveVersion(PromptVersion version) {
        try {
            dsl.insertInto(Db.PromptVersion.T)
                    .set(Db.PromptVersion.ID, version.id())
                    .set(Db.PromptVersion.PROMPT_ID, version.promptId())
                    .set(Db.PromptVersion.VERSION, version.version())
                    .set(Db.PromptVersion.BODY, version.body())
                    .set(Db.PromptVersion.CREATED_AT, Sql.ts(version.createdAt()))
                    .execute();
        } catch (DataAccessException e) {
            if (Sql.isUniqueViolation(e)) {
                throw new ConflictException("VERSION_CLASH", "version " + version.version() + " of prompt '"
                        + version.promptName() + "' was written concurrently; retry", version.promptName(), e);
            }
            throw e;
        }
    }

    @Override
    public Optional<Prompt> findAssigned(CategoryId categoryId) {
        return dsl.select().from(Db.Prompt.T).join(Db.CategoryPrompt.T)
                .on(Db.CategoryPrompt.PROMPT_ID.eq(Db.Prompt.ID))
                .where(Db.CategoryPrompt.CATEGORY_ID.eq(categoryId.value()))
                .fetchOptional(JooqCatalogRepositories::toPrompt);
    }

    @Override
    public void assign(CategoryId categoryId, UUID promptId) {
        dsl.insertInto(Db.CategoryPrompt.T)
                .set(Db.CategoryPrompt.CATEGORY_ID, categoryId.value())
                .set(Db.CategoryPrompt.PROMPT_ID, promptId)
                .onConflict(Db.CategoryPrompt.CATEGORY_ID).doUpdate().set(Db.CategoryPrompt.PROMPT_ID, promptId)
                .execute();
    }

    @Override
    public void unassign(CategoryId categoryId) {
        dsl.deleteFrom(Db.CategoryPrompt.T).where(Db.CategoryPrompt.CATEGORY_ID.eq(categoryId.value())).execute();
    }

    private static Prompt toPrompt(Record r) {
        return new Prompt(r.get(Db.Prompt.ID), r.get(Db.Prompt.NAME), LlmStage.valueOf(r.get(Db.Prompt.STAGE)),
                r.get(Db.Prompt.IS_DEFAULT));
    }

    private static PromptVersion toVersion(Record r) {
        return new PromptVersion(r.get(Db.PromptVersion.ID), r.get(Db.PromptVersion.PROMPT_ID),
                r.get(Db.Prompt.NAME), r.get(Db.PromptVersion.VERSION), r.get(Db.PromptVersion.BODY),
                Sql.instant(r.get(Db.PromptVersion.CREATED_AT)));
    }
}
