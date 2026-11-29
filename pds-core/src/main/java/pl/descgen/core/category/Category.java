package pl.descgen.core.category;

import org.jspecify.annotations.Nullable;

/**
 * One node of the category tree.
 *
 * @param id       identifier
 * @param parentId parent, null for a root
 * @param name     display name
 * @param path     names from the root, joined with " &gt; "
 * @param leaf     only leaves can hold offers
 * @param retired  missing from the latest dump; kept because data may still point at it
 */
public record Category(CategoryId id, @Nullable CategoryId parentId, String name, String path, boolean leaf,
        boolean retired) {

    public boolean assignable() {
        return leaf && !retired;
    }
}
