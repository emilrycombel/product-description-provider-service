package pl.descgen.core.prompt;

import java.util.List;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.category.CategoryId;

/**
 * The prompt that applies, and why.
 *
 * @param version       prompt version to use
 * @param inheritedFrom category the assignment was found on, null when the default applies
 * @param walked        categories checked, from the product's category up
 */
public record EffectivePrompt(PromptVersion version, @Nullable CategoryId inheritedFrom, List<CategoryId> walked) {

    public EffectivePrompt {
        walked = List.copyOf(walked);
    }

    public boolean isDefault() {
        return inheritedFrom == null;
    }
}
