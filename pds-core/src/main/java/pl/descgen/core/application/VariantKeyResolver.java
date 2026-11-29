package pl.descgen.core.application;

import java.util.Set;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.category.NearestAncestor;
import pl.descgen.core.port.out.CategoryRepository;
import pl.descgen.core.template.VariantKeys;

/** Variant keys for a category: nearest ancestor's list, else the shipped defaults. */
public final class VariantKeyResolver {

    private final CategoryRepository categories;

    public VariantKeyResolver(CategoryRepository categories) {
        this.categories = categories;
    }

    public Set<String> resolve(@Nullable CategoryId categoryId) {
        if (categoryId == null) {
            return VariantKeys.DEFAULTS;
        }
        return NearestAncestor.find(categories.chain(categoryId), categories::findVariantKeys)
                .map(NearestAncestor.Match::value)
                .orElse(VariantKeys.DEFAULTS);
    }
}
