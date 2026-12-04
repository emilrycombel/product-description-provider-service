package pl.descgen.core.category;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;

/**
 * Turns dump records into categories with full paths. Rejects cycles and duplicate ids; a parent
 * missing from the dump makes the child a root and is reported.
 */
public final class CategoryTreeBuilder {

    public static final String PATH_SEPARATOR = " > ";

    /**
     * Result of building the tree.
     *
     * @param categories every category with its path
     * @param warnings   problems that did not stop the import
     */
    public record Result(List<Category> categories, List<String> warnings) {

        public Result {
            categories = List.copyOf(categories);
            warnings = List.copyOf(warnings);
        }
    }

    public Result build(List<CategoryRecord> records) {
        Map<String, CategoryRecord> byId = new LinkedHashMap<>();
        for (CategoryRecord rec : records) {
            if (byId.putIfAbsent(rec.id(), rec) != null) {
                throw new InvalidInputException("CATEGORY_DUMP_INVALID", "duplicate category id " + rec.id());
            }
        }
        List<String> warnings = new ArrayList<>();
        Map<String, String> paths = new HashMap<>();
        List<Category> out = new ArrayList<>(byId.size());
        for (CategoryRecord rec : byId.values()) {
            String path = pathOf(rec, byId, paths, warnings);
            String parent = effectiveParent(rec, byId);
            out.add(new Category(CategoryId.of(rec.id()), parent == null ? null : CategoryId.of(parent),
                    rec.name(), path, rec.leaf(), rec.retired()));
        }
        return new Result(out, warnings);
    }

    private static @Nullable String effectiveParent(CategoryRecord rec, Map<String, CategoryRecord> byId) {
        String parent = rec.parentId();
        return parent != null && byId.containsKey(parent) ? parent : null;
    }

    private static String pathOf(CategoryRecord start, Map<String, CategoryRecord> byId,
            Map<String, String> cache, List<String> warnings) {
        List<CategoryRecord> chain = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        CategoryRecord current = start;
        String prefix = "";
        while (true) {
            String cached = cache.get(current.id());
            if (cached != null) {
                prefix = cached;
                break;
            }
            if (!seen.add(current.id())) {
                throw new InvalidInputException("CATEGORY_DUMP_INVALID", "cycle in category tree at " + current.id());
            }
            chain.add(current);
            String parentId = current.parentId();
            if (parentId == null) {
                break;
            }
            CategoryRecord parent = byId.get(parentId);
            if (parent == null) {
                warnings.add("category " + current.id() + " has unknown parent " + parentId + "; treated as a root");
                break;
            }
            current = parent;
        }
        StringBuilder path = new StringBuilder(prefix);
        for (int i = chain.size() - 1; i >= 0; i--) {
            CategoryRecord rec = chain.get(i);
            if (!path.isEmpty()) {
                path.append(PATH_SEPARATOR);
            }
            path.append(rec.name());
            cache.put(rec.id(), path.toString());
        }
        return path.toString();
    }
}
