package pl.descgen.core.port.out;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;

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

    /** Upserts the dump and retires categories absent from it, in one transaction. */
    ImportStats replaceAll(List<Category> categories, Instant now);

    long count();

    Optional<Set<String>> findVariantKeys(CategoryId id);

    void setVariantKeys(CategoryId id, Set<String> keys);

    void clearVariantKeys(CategoryId id);
}
