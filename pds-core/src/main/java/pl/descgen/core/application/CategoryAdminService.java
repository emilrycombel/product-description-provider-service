package pl.descgen.core.application;

import java.io.InputStream;
import java.util.Set;
import java.util.regex.Pattern;
import pl.descgen.core.category.Category;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.job.JobType;
import pl.descgen.core.port.in.CategoryAdministration;
import pl.descgen.core.port.out.CategoryRepository;
import pl.descgen.core.port.out.FileStaging;
import pl.descgen.core.template.VariantKeys;

/** Category dump import and variant-key settings. */
public final class CategoryAdminService implements CategoryAdministration {

    static final long MAX_DUMP_BYTES = 200L * 1024 * 1024;
    private static final Pattern KEY = Pattern.compile("[a-zA-Z][a-zA-Z0-9]{0,63}");

    private final CategoryRepository categories;
    private final FileStaging staging;
    private final JobSubmitter submitter;
    private final VariantKeyResolver variantKeys;

    public CategoryAdminService(CategoryRepository categories, FileStaging staging, JobSubmitter submitter,
            VariantKeyResolver variantKeys) {
        this.categories = categories;
        this.staging = staging;
        this.submitter = submitter;
        this.variantKeys = variantKeys;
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
