package pl.descgen.core.port.in;

import java.io.InputStream;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.category.CategoryNode;
import pl.descgen.core.job.JobTicket;

/**
 * Category dump import, browsing, manual edits and per-category settings. Manual edits last until
 * the next import, which makes the tree match the dump again; export the tree to keep them.
 */
public interface CategoryAdministration {

    JobTicket submitImport(InputStream dump);

    Category category(CategoryId id);

    /** Direct children by name, retired ones included; the roots when {@code parent} is null. */
    List<CategoryNode> children(@Nullable CategoryId parent);

    /** The category and its ancestors, root first. */
    List<Category> ancestors(CategoryId id);

    /** Categories whose id equals the text or whose name contains it. */
    List<Category> search(String text, int limit);

    /** Every category, retired ones included, by path: the tree as an import dump. */
    List<Category> export();

    /**
     * Adds a category. A leaf parent stops being a leaf, as only leaves hold offers.
     *
     * @param parent null for a new root
     */
    Category create(CategoryId id, @Nullable CategoryId parent, String name, boolean leaf);

    /** Renames (updating the paths below it) and sets whether it is a leaf. */
    Category update(CategoryId id, String name, boolean leaf);

    /** Retires the category and everything below it; data pointing at them keeps working. */
    Category retire(CategoryId id);

    /** Brings back one retired category; its parent must be active. */
    Category restore(CategoryId id);

    /**
     * Variant keys of a category.
     *
     * @param own       keys set on the category itself, empty if none
     * @param effective keys that apply (own, inherited or shipped defaults)
     */
    record VariantKeysView(Set<String> own, Set<String> effective) {

        public VariantKeysView {
            own = Set.copyOf(own);
            effective = Set.copyOf(effective);
        }
    }

    VariantKeysView variantKeys(CategoryId id);

    void setVariantKeys(CategoryId id, Set<String> keys);

    void clearVariantKeys(CategoryId id);
}
