package pl.descgen.core.application;

import java.io.InputStream;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.category.CategoryNode;
import pl.descgen.core.category.CategoryTreeBuilder;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.job.JobType;
import pl.descgen.core.port.in.CategoryAdministration;
import pl.descgen.core.port.out.CategoryRepository;
import pl.descgen.core.port.out.FileStaging;
import pl.descgen.core.template.VariantKeys;

/** Category dump import, browsing, manual edits and variant-key settings. */
public final class CategoryAdminService implements CategoryAdministration {

    static final long MAX_DUMP_BYTES = 200L * 1024 * 1024;
    static final int MAX_NAME_LENGTH = 250;
    static final int MAX_SEARCH_RESULTS = 500;
    private static final Pattern KEY = Pattern.compile("[a-zA-Z][a-zA-Z0-9]{0,63}");

    private final CategoryRepository categories;
    private final FileStaging staging;
    private final JobSubmitter submitter;
    private final VariantKeyResolver variantKeys;
    private final Clock clock;

    public CategoryAdminService(CategoryRepository categories, FileStaging staging, JobSubmitter submitter,
            VariantKeyResolver variantKeys, Clock clock) {
        this.categories = categories;
        this.staging = staging;
        this.submitter = submitter;
        this.variantKeys = variantKeys;
        this.clock = clock;
    }

    @Override
    @SuppressWarnings("PMD.AvoidCatchingGenericException") // cleanup on any failure, then rethrow
    public JobTicket submitImport(InputStream dump) {
        String reference = staging.stage(dump, MAX_DUMP_BYTES);
        try {
            return submitter.submit(JobType.IMPORT_CATEGORIES, null, new JobRequest.ImportCategories(reference));
        } catch (RuntimeException e) {
            // no job references the file: enqueue is a single insert that either stores the job or throws
            staging.delete(reference);
            throw e;
        }
    }

    @Override
    public Category category(CategoryId id) {
        return categories.find(id).orElseThrow(() -> new NotFoundException("category", id.value()));
    }

    @Override
    public List<CategoryNode> children(@Nullable CategoryId parent) {
        if (parent != null) {
            category(parent);
        }
        return categories.children(parent);
    }

    @Override
    public List<Category> ancestors(CategoryId id) {
        category(id);
        List<Category> out = new ArrayList<>();
        for (CategoryId each : categories.chain(id)) {
            categories.find(each).ifPresent(c -> out.add(0, c));
        }
        return out;
    }

    @Override
    public List<Category> search(String text, int limit) {
        String query = text.strip();
        if (query.isEmpty()) {
            return List.of();
        }
        // matched here, not in SQL: lower() leaves "Ł" uppercase in a database created with the C locale
        String needle = query.toLowerCase(Locale.ROOT);
        return categories.all().stream()
                .filter(c -> c.id().value().equals(query) || c.name().toLowerCase(Locale.ROOT).contains(needle))
                .limit(Math.clamp(limit, 1, MAX_SEARCH_RESULTS))
                .toList();
    }

    @Override
    public List<Category> export() {
        return categories.all();
    }

    @Override
    public Category create(CategoryId id, @Nullable CategoryId parent, String name, boolean leaf) {
        String clean = validName(name);
        return categories.exclusively(() -> {
            if (categories.find(id).isPresent()) {
                throw new ConflictException("CATEGORY_EXISTS", "category " + id.value() + " already exists"
                        + "; edit or restore it instead", id.value());
            }
            List<Category> changed = new ArrayList<>();
            String path = clean;
            if (parent != null) {
                Category above = category(parent);
                if (above.retired()) {
                    throw new InvalidInputException("parent " + parent.value() + " is retired; restore it first");
                }
                path = above.path() + CategoryTreeBuilder.PATH_SEPARATOR + clean;
                branch(above).ifPresent(changed::add);
            }
            Category created = new Category(id, parent, clean, path, leaf, false);
            changed.add(created);
            categories.saveAll(changed, clock.instant());
            return created;
        });
    }

    @Override
    public Category update(CategoryId id, String name, boolean leaf) {
        String clean = validName(name);
        return categories.exclusively(() -> {
            Category current = category(id);
            List<Category> below = categories.descendants(id);
            if (leaf && below.stream().anyMatch(c -> !c.retired())) {
                throw new InvalidInputException("category " + id.value()
                        + " has subcategories, so it cannot be a leaf");
            }
            CategoryId parent = current.parentId();
            String path = parent == null ? clean : categories.find(parent)
                    .map(p -> p.path() + CategoryTreeBuilder.PATH_SEPARATOR + clean).orElse(clean);
            Category updated = new Category(id, parent, clean, path, leaf, current.retired());
            List<Category> changed = new ArrayList<>();
            changed.add(updated);
            Map<CategoryId, List<Category>> byParent = new HashMap<>();
            for (Category c : below) {
                byParent.computeIfAbsent(Objects.requireNonNull(c.parentId()), k -> new ArrayList<>()).add(c);
            }
            rebuildPaths(id, path, byParent, changed);
            categories.saveAll(changed, clock.instant());
            return updated;
        });
    }

    /**
     * Recomputes the paths below a category from parent links and names, retired categories
     * included. Paths are not sliced from the old path: an import may have left them inconsistent.
     */
    private static void rebuildPaths(CategoryId parent, String parentPath, Map<CategoryId, List<Category>> byParent,
            List<Category> changed) {
        for (Category c : byParent.getOrDefault(parent, List.of())) {
            String path = parentPath + CategoryTreeBuilder.PATH_SEPARATOR + c.name();
            if (!path.equals(c.path())) {
                changed.add(new Category(c.id(), c.parentId(), c.name(), path, c.leaf(), c.retired()));
            }
            rebuildPaths(c.id(), path, byParent, changed);
        }
    }

    @Override
    public Category retire(CategoryId id) {
        return categories.exclusively(() -> {
            Category current = category(id);
            List<Category> changed = new ArrayList<>();
            changed.add(current);
            changed.addAll(categories.descendants(id));
            categories.saveAll(changed.stream().filter(c -> !c.retired())
                    .map(c -> new Category(c.id(), c.parentId(), c.name(), c.path(), c.leaf(), true)).toList(),
                    clock.instant());
            return category(id);
        });
    }

    @Override
    public Category restore(CategoryId id) {
        return categories.exclusively(() -> {
            Category current = category(id);
            CategoryId parent = current.parentId();
            List<Category> changed = new ArrayList<>();
            Optional<Category> above = parent == null ? Optional.empty() : categories.find(parent);
            if (above.map(Category::retired).orElse(false)) {
                throw new InvalidInputException("parent " + Objects.requireNonNull(parent).value()
                        + " is retired; restore it first");
            }
            // a parent marked as leaf while this child was retired holds an active child again
            above.flatMap(CategoryAdminService::branch).ifPresent(changed::add);
            // the path from the parent as it is now: an import may have renamed it after retiring this one
            String path = above.map(p -> p.path() + CategoryTreeBuilder.PATH_SEPARATOR + current.name())
                    .orElse(current.name());
            Category restored = new Category(id, parent, current.name(), path, current.leaf(), false);
            changed.add(restored);
            categories.saveAll(changed, clock.instant());
            return restored;
        });
    }

    /** The parent turned into a branch if it is a leaf: only leaves hold offers, so a parent cannot be one. */
    private static Optional<Category> branch(Category parent) {
        return parent.leaf() ? Optional.of(new Category(parent.id(), parent.parentId(), parent.name(), parent.path(),
                false, parent.retired())) : Optional.empty();
    }

    private static String validName(String name) {
        String clean = name.strip();
        if (clean.isEmpty() || clean.length() > MAX_NAME_LENGTH) {
            throw new InvalidInputException("name must have 1 to " + MAX_NAME_LENGTH + " characters");
        }
        if (clean.contains(CategoryTreeBuilder.PATH_SEPARATOR.strip())) {
            throw new InvalidInputException("name must not contain '>', which separates path levels");
        }
        return clean;
    }

    @Override
    public VariantKeysView variantKeys(CategoryId id) {
        category(id);
        return new VariantKeysView(categories.findVariantKeys(id).orElse(Set.of()), variantKeys.resolve(id));
    }

    @Override
    public void setVariantKeys(CategoryId id, Set<String> keys) {
        category(id);
        Set<String> normalized = VariantKeys.normalize(keys);
        if (normalized.isEmpty()) {
            throw new InvalidInputException("give at least one variant key, or clear them to inherit");
        }
        for (String key : normalized) {
            if (!KEY.matcher(key).matches()) {
                throw new InvalidInputException("variant key must be a camelCase fact key: " + key);
            }
        }
        categories.setVariantKeys(id, normalized);
    }

    @Override
    public void clearVariantKeys(CategoryId id) {
        category(id);
        categories.clearVariantKeys(id);
    }
}
