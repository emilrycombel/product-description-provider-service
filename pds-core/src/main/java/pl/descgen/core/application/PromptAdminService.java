package pl.descgen.core.application;

import java.io.InputStream;
import java.io.OutputStream;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.Names;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.in.PromptAdministration;
import pl.descgen.core.port.out.CategoryRepository;
import pl.descgen.core.port.out.IdGenerator;
import pl.descgen.core.port.out.PromptFileFormat;
import pl.descgen.core.port.out.PromptRepository;
import pl.descgen.core.prompt.EffectivePrompt;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptBundle;
import pl.descgen.core.prompt.PromptImportReport;
import pl.descgen.core.prompt.PromptVersion;

/** Prompt administration. Versions are append-only; only DESCRIPTION prompts go on categories. */
public final class PromptAdminService implements PromptAdministration {

    private final PromptRepository prompts;
    private final CategoryRepository categories;
    private final PromptResolver resolver;
    private final IdGenerator ids;
    private final Clock clock;
    private final PromptFileFormat format;

    public PromptAdminService(PromptRepository prompts, CategoryRepository categories, PromptResolver resolver,
            IdGenerator ids, Clock clock, PromptFileFormat format) {
        this.prompts = prompts;
        this.categories = categories;
        this.resolver = resolver;
        this.ids = ids;
        this.clock = clock;
        this.format = format;
    }

    @Override
    public List<Prompt> prompts() {
        return prompts.list();
    }

    @Override
    public PromptVersion create(String name, LlmStage stage, boolean isDefault, String body) {
        if (prompts.findByName(name).isPresent()) {
            throw new ConflictException("PROMPT_EXISTS", "prompt '" + name + "' already exists", name);
        }
        Prompt prompt = new Prompt(ids.newId(), name, stage, isDefault);
        // built before the first write, so an invalid body changes nothing
        PromptVersion version = new PromptVersion(ids.newId(), prompt.id(), name, 1, body, clock.instant());
        prompts.save(prompt);
        prompts.saveVersion(version);
        return version;
    }

    @Override
    public PromptVersion addVersion(String name, String body) {
        Prompt prompt = prompt(name);
        int next = prompts.latestVersion(prompt.id()).map(v -> v.version() + 1).orElse(1);
        PromptVersion version = new PromptVersion(ids.newId(), prompt.id(), name, next, body, clock.instant());
        prompts.saveVersion(version);
        return version;
    }

    @Override
    public List<PromptVersion> versions(String name) {
        return prompts.versions(prompt(name).id());
    }

    @Override
    public PromptVersion version(String name, int version) {
        return versions(name).stream()
                .filter(v -> v.version() == version)
                .findFirst()
                .orElseThrow(() -> new NotFoundException("prompt version", name + "@" + version));
    }

    @Override
    public void makeDefault(String name) {
        Prompt prompt = prompt(name);
        prompts.save(new Prompt(prompt.id(), prompt.name(), prompt.stage(), true));
    }

    @Override
    public void assign(CategoryId categoryId, String promptName) {
        requireCategory(categoryId);
        Prompt prompt = prompt(promptName);
        if (prompt.stage() != LlmStage.DESCRIPTION) {
            throw new InvalidInputException("WRONG_STAGE",
                    "only DESCRIPTION prompts can be assigned to categories; '"
                            + promptName + "' is " + prompt.stage());
        }
        prompts.assign(categoryId, prompt.id());
    }

    @Override
    public void unassign(CategoryId categoryId) {
        prompts.unassign(categoryId);
    }

    @Override
    public EffectivePrompt effective(CategoryId categoryId) {
        requireCategory(categoryId);
        return resolver.resolve(LlmStage.DESCRIPTION, categoryId);
    }

    @Override
    public List<PromptBundle> export() {
        Map<UUID, List<CategoryId>> assigned = new HashMap<>();
        prompts.assignments().forEach((category, promptId) ->
                assigned.computeIfAbsent(promptId, k -> new ArrayList<>()).add(category));
        List<PromptBundle> out = new ArrayList<>();
        for (Prompt prompt : prompts.list()) {
            List<PromptBundle.Version> versions = prompts.versions(prompt.id()).stream()
                    .sorted(Comparator.comparingInt(PromptVersion::version))
                    .map(v -> new PromptBundle.Version(v.version(), v.body(), v.createdAt()))
                    .toList();
            List<CategoryId> categoryIds = assigned.getOrDefault(prompt.id(), List.of()).stream()
                    .sorted(Comparator.comparing(CategoryId::value)).toList();
            out.add(new PromptBundle(prompt.name(), prompt.stage(), prompt.isDefault(), versions, categoryIds));
        }
        out.sort(Comparator.comparing(PromptBundle::name));
        return out;
    }

    @Override
    public void exportTo(OutputStream out) {
        format.write(export(), out);
    }

    @Override
    public PromptImportReport importFrom(InputStream in) {
        return importPrompts(format.read(in));
    }

    @Override
    public PromptImportReport importPrompts(List<PromptBundle> bundles) {
        check(bundles);
        ImportTally tally = new ImportTally();
        bundles.forEach(bundle -> importOne(bundle, tally));
        return new PromptImportReport(tally.created, tally.added, tally.defaults, tally.assignments,
                List.copyOf(tally.skipped));
    }

    /** What an import has done so far. */
    private static final class ImportTally {
        private final List<String> created = new ArrayList<>();
        private final List<String> defaults = new ArrayList<>();
        private final Set<String> skipped = new TreeSet<>();
        private int added;
        private int assignments;
    }

    private void importOne(PromptBundle bundle, ImportTally tally) {
        List<String> bodies = bundle.versions().stream().map(PromptBundle.Version::body).toList();
        Optional<Prompt> existing = prompts.findByName(bundle.name());
        List<String> have = new ArrayList<>();
        if (existing.isEmpty()) {
            create(bundle.name(), bundle.stage(), false, bodies.get(0));
            tally.created.add(bundle.name());
            have.add(bodies.get(0));
            tally.added++;
        } else {
            prompts.versions(existing.get().id()).stream()
                    .sorted(Comparator.comparingInt(PromptVersion::version))
                    .forEach(v -> have.add(v.body()));
        }
        for (String body : bodies) {
            if (!have.contains(body)) {
                addVersion(bundle.name(), body);
                have.add(body);
                tally.added++;
            }
        }
        String current = bodies.get(bodies.size() - 1);
        if (!have.get(have.size() - 1).equals(current)) {
            // the file's current text was an older version here: make it the newest again
            addVersion(bundle.name(), current);
            tally.added++;
        }
        if (bundle.isDefault() && !existing.map(Prompt::isDefault).orElse(false)) {
            makeDefault(bundle.name());
            tally.defaults.add(bundle.name());
        }
        for (CategoryId category : bundle.categories()) {
            if (categories.find(category).isEmpty()) {
                tally.skipped.add(category.value());
            } else if (prompts.findAssigned(category).isEmpty()) {
                assign(category, bundle.name());
                tally.assignments++;
            }
        }
    }

    /**
     * Refuses a file that could only be imported in part, or that would replace something: a
     * stage's current default, or the prompt a category uses. Nothing is written before this.
     */
    private void check(List<PromptBundle> bundles) {
        if (bundles.isEmpty()) {
            throw new InvalidInputException("the file has no prompts");
        }
        Set<String> names = new HashSet<>();
        Set<LlmStage> defaultStages = EnumSet.noneOf(LlmStage.class);
        Map<CategoryId, String> assigned = new HashMap<>();
        for (PromptBundle bundle : bundles) {
            if (!names.add(bundle.name())) {
                throw new InvalidInputException("prompt '" + bundle.name() + "' appears twice in the file");
            }
            checkShape(bundle);
            if (bundle.isDefault()) {
                checkDefault(bundle, defaultStages);
            }
            checkCategories(bundle, assigned);
        }
    }

    private void checkShape(PromptBundle bundle) {
        if (bundle.versions().isEmpty()) {
            throw new InvalidInputException("prompt '" + bundle.name() + "' has no versions");
        }
        prompts.findByName(bundle.name()).filter(p -> p.stage() != bundle.stage()).ifPresent(p -> {
            throw new ConflictException("PROMPT_STAGE_MISMATCH", "prompt '" + bundle.name() + "' is "
                    + p.stage() + " here but " + bundle.stage() + " in the file", bundle.name());
        });
        if (bundle.stage() != LlmStage.DESCRIPTION && !bundle.categories().isEmpty()) {
            throw new InvalidInputException("WRONG_STAGE", "prompt '" + bundle.name()
                    + "' is assigned to categories but only DESCRIPTION prompts can be");
        }
        // the same checks a stored prompt and version get
        Names.requireValid("prompt", bundle.name());
        bundle.versions().forEach(v -> PromptVersion.requireValidBody(v.body()));
    }

    /** A default may be set where its stage has none, or confirmed; never moved from another prompt. */
    private void checkDefault(PromptBundle bundle, Set<LlmStage> defaultStages) {
        if (!defaultStages.add(bundle.stage())) {
            throw new InvalidInputException("the file has two defaults for " + bundle.stage());
        }
        prompts.findDefault(bundle.stage()).filter(d -> !d.name().equals(bundle.name())).ifPresent(d -> {
            throw new ConflictException("PROMPT_DEFAULT_TAKEN", "the file makes '" + bundle.name() + "' the "
                    + bundle.stage() + " default, but '" + d.name() + "' is the default here; an import does not "
                    + "replace defaults", bundle.name());
        });
    }

    /** A category may get a prompt where it has none, or keep the same one; never move to another. */
    private void checkCategories(PromptBundle bundle, Map<CategoryId, String> assigned) {
        for (CategoryId category : bundle.categories()) {
            String other = assigned.putIfAbsent(category, bundle.name());
            if (other != null && !other.equals(bundle.name())) {
                throw new InvalidInputException("category " + category.value() + " is assigned to both '" + other
                        + "' and '" + bundle.name() + "' in the file");
            }
            prompts.findAssigned(category).filter(p -> !p.name().equals(bundle.name())).ifPresent(p -> {
                throw new ConflictException("CATEGORY_PROMPT_TAKEN", "category " + category.value() + " uses '"
                        + p.name() + "' here; the file assigns it to '" + bundle.name()
                        + "', and an import does not replace assignments", category.value());
            });
        }
    }

    private Prompt prompt(String name) {
        return prompts.findByName(name).orElseThrow(() -> new NotFoundException("prompt", name));
    }

    private void requireCategory(CategoryId categoryId) {
        if (categories.find(categoryId).isEmpty()) {
            throw new NotFoundException("category", categoryId.value());
        }
    }
}
