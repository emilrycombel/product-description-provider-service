package pl.descgen.core.category;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * The inheritance rule shared by prompts and variant keys: walk from the category to the root and
 * take the first value found.
 */
public final class NearestAncestor {

    private NearestAncestor() {
    }

    /**
     * A value found on the chain.
     *
     * @param value   the value
     * @param foundAt category that holds it
     * @param depth   0 for the category itself, 1 for its parent, and so on
     * @param <T>     value type
     */
    public record Match<T>(T value, CategoryId foundAt, int depth) {
    }

    /**
     * Finds the nearest value.
     *
     * @param chainLeafToRoot the category first, then its ancestors up to the root
     * @param lookup          value held directly by a category, if any
     * @param <T>             value type
     * @return the nearest match, or empty when no category on the chain holds a value
     */
    public static <T> Optional<Match<T>> find(List<CategoryId> chainLeafToRoot,
            Function<CategoryId, Optional<T>> lookup) {
        for (int depth = 0; depth < chainLeafToRoot.size(); depth++) {
            CategoryId id = chainLeafToRoot.get(depth);
            Optional<T> value = lookup.apply(id);
            if (value.isPresent()) {
                return Optional.of(new Match<>(value.get(), id, depth));
            }
        }
        return Optional.empty();
    }
}
