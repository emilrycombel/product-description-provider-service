package pl.descgen.core.port.out;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.category.CategoryNode;

/** The imported Allegro category tree and per-category settings. */
public interface CategoryRepository {

    /**
     * Counts from an import.
     *
     * @param inserted new categories
     * @param updated  changed categories
     * @param retired  categories missing from the dump
     */
    record ImportStats(int inserted, int updated, int retired) {
    }

    Optional<Category> find(CategoryId id);

    /** The category and its ancestors, leaf first; empty if unknown. */
    List<CategoryId> chain(CategoryId id);

    /** Every assignable category: active leaves. Ranking happens in the core, see {@code CategoryRanker}. */
    List<Category> assignableLeaves();

    /** Upserts the dump and retires categories absent from it, in one transaction under the category-tree lock. */
    ImportStats replaceAll(List<Category> categories, Instant now);

    long count();

    /** Direct children with their own child counts, by name; roots when {@code parent} is null. */
    List<CategoryNode> children(@Nullable CategoryId parent);

    /** All descendants, without the category itself. */
    List<Category> descendants(CategoryId id);

    /** Every category, retired ones included, by path. */
    List<Category> all();

    /**
     * Runs category edits one at a time: holds the category-tree lock and one transaction for the
     * whole work, so its reads see every earlier edit or import, and no other edit or import runs
     * in between. {@link #replaceAll} takes the same lock. Nested calls join the outer one.
     */
    <T> T exclusively(Supplier<T> work);

    /** Inserts or updates these categories as given, in one transaction; others are untouched. */
    void saveAll(List<Category> categories, Instant now);

    Optional<Set<String>> findVariantKeys(CategoryId id);

    void setVariantKeys(CategoryId id, Set<String> keys);

    void clearVariantKeys(CategoryId id);
}
