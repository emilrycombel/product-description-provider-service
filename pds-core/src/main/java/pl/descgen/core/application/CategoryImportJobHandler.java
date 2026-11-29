package pl.descgen.core.application;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.util.List;
import pl.descgen.core.category.CategoryRecord;
import pl.descgen.core.category.CategoryTreeBuilder;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.job.Job;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobType;
import pl.descgen.core.port.out.CategoryDumpReader;
import pl.descgen.core.port.out.CategoryRepository;
import pl.descgen.core.port.out.FileStaging;

/** Imports a staged Allegro category dump: parse, build paths, upsert, retire the missing. */
public final class CategoryImportJobHandler implements JobHandler {

    private final FileStaging staging;
    private final CategoryDumpReader reader;
    private final CategoryRepository categories;
    private final Clock clock;
    private final CategoryTreeBuilder builder = new CategoryTreeBuilder();

    public CategoryImportJobHandler(FileStaging staging, CategoryDumpReader reader, CategoryRepository categories,
            Clock clock) {
        this.staging = staging;
        this.reader = reader;
        this.categories = categories;
        this.clock = clock;
    }

    @Override
    public JobType type() {
        return JobType.IMPORT_CATEGORIES;
    }

    @Override
    public String handle(Job job) {
        if (!(job.request() instanceof JobRequest.ImportCategories request)) {
            throw new IllegalArgumentException("not a category import job: " + job.id());
        }
        CategoryTreeBuilder.Result tree;
        try {
            tree = builder.build(read(request.stagedFile()));
        } catch (InvalidInputException e) {
            // the dump itself is bad: no retry will succeed, so the upload is not kept
            staging.delete(request.stagedFile());
            throw e;
        }
        CategoryRepository.ImportStats stats = categories.replaceAll(tree.categories(), clock.instant());
        staging.delete(request.stagedFile());
        return ResultPaths.categories() + "?inserted=" + stats.inserted() + "&updated=" + stats.updated()
                + "&retired=" + stats.retired() + "&warnings=" + tree.warnings().size();
    }

    private List<CategoryRecord> read(String stagedFile) {
        List<CategoryRecord> records;
        try (InputStream in = staging.open(stagedFile)) {
            records = reader.read(in);
        } catch (IOException e) {
            throw new InvalidInputException("CATEGORY_DUMP_INVALID", "cannot read the dump: " + e.getMessage(), e);
        }
        if (records.isEmpty()) {
            throw new InvalidInputException("CATEGORY_DUMP_INVALID", "the dump contains no categories");
        }
        return records;
    }
}
