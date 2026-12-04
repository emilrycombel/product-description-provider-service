package pl.descgen.core.prompt;

import java.util.List;

/**
 * What a prompt import changed. Imports only add: nothing is deleted or rewritten.
 *
 * @param created           prompts that did not exist
 * @param versionsAdded     versions added to new or existing prompts
 * @param defaults          prompts made the default of their stage
 * @param assignments       category assignments written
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
