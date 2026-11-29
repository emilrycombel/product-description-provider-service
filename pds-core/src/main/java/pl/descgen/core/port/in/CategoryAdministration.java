package pl.descgen.core.port.in;

import java.io.InputStream;
import java.util.Set;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.job.JobTicket;

/** Category dump import and per-category settings. */
public interface CategoryAdministration {

    JobTicket submitImport(InputStream dump);

    Category category(CategoryId id);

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
