package pl.descgen.core.description;

import java.util.List;

/**
 * A description before it is stored: from a model, a repair turn or a template.
 *
 * @param title          Allegro offer title
 * @param sections       sections in display order
 * @param gpsr           safety information
 * @param modelWarnings  {@code validation_warnings} reported by the model
 */
public record DescriptionDraft(String title, List<DescriptionSection> sections, Gpsr gpsr,
        List<String> modelWarnings) {

    public DescriptionDraft {
        title = title.strip();
        sections = List.copyOf(sections);
        modelWarnings = List.copyOf(modelWarnings);
    }

    public DescriptionDraft withSections(List<DescriptionSection> newSections) {
        return new DescriptionDraft(title, newSections, gpsr, modelWarnings);
    }

    public DescriptionDraft withExtraWarnings(List<String> extra) {
        return new DescriptionDraft(title, sections,
                gpsr, java.util.stream.Stream.concat(modelWarnings.stream(), extra.stream()).toList());
    }
}
