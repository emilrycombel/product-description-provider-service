package pl.descgen.core.category;

/**
 * A category with the number of its direct children, for browsing the tree.
 *
 * @param category the category
 * @param children direct children, retired ones included
 */
public record CategoryNode(Category category, int children) {
}
