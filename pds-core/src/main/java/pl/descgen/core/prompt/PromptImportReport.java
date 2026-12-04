package pl.descgen.core.prompt;

import java.util.List;

/**
 * What a prompt import changed. Imports only add: they never delete, never replace a stage's
 * default and never move a category to another prompt; a file that would is refused.
 *
 * @param created           prompts that did not exist
 * @param versionsAdded     versions added to new or existing prompts
 * @param defaults          prompts made the default of their stage
 * @param assignments       category assignments written (categories that had no prompt)
 * @param skippedCategories categories in the file that do not exist here
 */
public record PromptImportReport(List<String> created, int versionsAdded, List<String> defaults, int assignments,
        List<String> skippedCategories) {

    public PromptImportReport {
        created = List.copyOf(created);
        defaults = List.copyOf(defaults);
        skippedCategories = List.copyOf(skippedCategories);
    }
}
