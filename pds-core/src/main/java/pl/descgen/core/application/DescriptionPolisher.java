package pl.descgen.core.application;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.description.DescriptionItem;
import pl.descgen.core.description.DescriptionSection;
import pl.descgen.core.description.HtmlPolicy;
import pl.descgen.core.description.ProtectedTokens;
import pl.descgen.core.llm.ResolvedModel;
import pl.descgen.core.port.out.LlmGateway;

/**
 * Language polish that cannot change facts: each polished text is accepted only if it keeps every
 * protected token and still passes the HTML whitelist; otherwise the original stays.
 */
public final class DescriptionPolisher {

    private final LlmGateway llm;
    private final HtmlPolicy htmlPolicy = new HtmlPolicy();

    public DescriptionPolisher(LlmGateway llm) {
        this.llm = llm;
    }

    /**
     * Result of a polish pass.
     *
     * @param sections sections with accepted polishes applied
     * @param warnings rejected polishes, for the description's warnings
     * @param applied  number of texts replaced
     */
    public record Outcome(List<DescriptionSection> sections, List<String> warnings, int applied) {

        public Outcome {
            sections = List.copyOf(sections);
            warnings = List.copyOf(warnings);
        }
    }

    /**
     * Polishes text items.
     *
     * @param sections    sections
     * @param onlyKeys    section keys to polish, or null for all
     * @param prompt      polish system prompt
     * @param language    BCP 47 tag
     * @param model       polish model
     * @return the outcome
     */
    public Outcome polish(List<DescriptionSection> sections, @Nullable Set<String> onlyKeys, String prompt,
            String language, ResolvedModel model) {
        List<String> originals = new ArrayList<>();
        for (DescriptionSection section : sections) {
            if (onlyKeys == null || onlyKeys.contains(section.sectionKey())) {
                section.texts().forEach(t -> originals.add(t.html()));
            }
        }
        if (originals.isEmpty()) {
            return new Outcome(sections, List.of(), 0);
        }
        List<String> polished = llm.polish(originals, prompt, language, model);
        if (polished.size() != originals.size()) {
            return new Outcome(sections, List.of("polish skipped: model returned " + polished.size()
                    + " texts for " + originals.size()), 0);
        }
        List<String> warnings = new ArrayList<>();
        List<DescriptionSection> out = new ArrayList<>();
        int index = 0;
        int applied = 0;
        for (DescriptionSection section : sections) {
            if (onlyKeys != null && !onlyKeys.contains(section.sectionKey())) {
                out.add(section);
                continue;
            }
            List<DescriptionItem> items = new ArrayList<>();
            for (DescriptionItem item : section.items()) {
                if (item instanceof DescriptionItem.Text text) {
                    String candidate = polished.get(index++);
                    String rejection = rejection(text.html(), candidate);
                    if (rejection == null) {
                        items.add(new DescriptionItem.Text(candidate));
                        applied++;
                    } else {
                        items.add(text);
                        warnings.add("polish rejected in " + section.sectionKey() + ": " + rejection);
                    }
                } else {
                    items.add(item);
                }
            }
            out.add(section.withItems(items));
        }
        return new Outcome(out, warnings, applied);
    }

    private @Nullable String rejection(String original, String candidate) {
        List<String> html = htmlPolicy.violations(candidate);
        if (!html.isEmpty()) {
            return "invalid HTML (" + html.get(0) + ")";
        }
        List<String> tokens = ProtectedTokens.differences(original, candidate);
        return tokens.isEmpty() ? null : "changed protected tokens " + tokens;
    }
}
