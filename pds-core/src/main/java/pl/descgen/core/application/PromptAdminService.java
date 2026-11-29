package pl.descgen.core.application;

import java.time.Clock;
import java.util.List;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ConflictException;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.NotFoundException;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.in.PromptAdministration;
import pl.descgen.core.port.out.CategoryRepository;
import pl.descgen.core.port.out.IdGenerator;
import pl.descgen.core.port.out.PromptRepository;
import pl.descgen.core.prompt.EffectivePrompt;
import pl.descgen.core.prompt.Prompt;
import pl.descgen.core.prompt.PromptVersion;

/** Prompt administration. Versions are append-only; only DESCRIPTION prompts go on categories. */
public final class PromptAdminService implements PromptAdministration {

    private final PromptRepository prompts;
    private final CategoryRepository categories;
    private final PromptResolver resolver;
    private final IdGenerator ids;
    private final Clock clock;

    public PromptAdminService(PromptRepository prompts, CategoryRepository categories, PromptResolver resolver,
            IdGenerator ids, Clock clock) {
        this.prompts = prompts;
        this.categories = categories;
        this.resolver = resolver;
        this.ids = ids;
        this.clock = clock;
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

    private Prompt prompt(String name) {
        return prompts.findByName(name).orElseThrow(() -> new NotFoundException("prompt", name));
    }

    private void requireCategory(CategoryId categoryId) {
        if (categories.find(categoryId).isEmpty()) {
            throw new NotFoundException("category", categoryId.value());
        }
    }
}
