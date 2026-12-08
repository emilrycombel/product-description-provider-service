package pl.descgen.core.offer;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import pl.descgen.core.common.JsonText;
import pl.descgen.core.description.HtmlPolicy;
import pl.descgen.core.description.TitleRules;

/**
 * The service's own checks of the models' answers. They do not fail a step: the answer is kept, and the
 * findings are stored with it, because a person decides what to apply.
 */
public final class OfferChecks {

    static final int MAX_SECTIONS = 100;
    static final int MAX_ITEMS = 2;
    static final int MAX_DESCRIPTION_BYTES = 40_000;
    private static final int GOOD = 85;
    private static final int MINOR = 70;
    private static final int NEEDS_IMPROVEMENT = 50;

    private final HtmlPolicy html = new HtmlPolicy();

    /**
     * Whether the overall score follows the auditor prompt's formula for the declared scope (TEXT_ONLY
     * without a gallery score, FULL_LISTING with one), and its classification the thresholds.
     */
    public List<String> audit(OfferAudit audit) {
        List<String> out = new ArrayList<>();
        boolean full = scope(audit, out);
        formula(audit, full, out);
        String expectedClass = classification(audit.qualityScore());
        if (!expectedClass.equals(audit.classification())) {
            out.add("classification " + audit.classification() + " does not match quality_score "
                    + audit.qualityScore() + " (" + expectedClass + ")");
        }
        return out;
    }

    /** Whether the FULL_LISTING formula applies: declared so and with a gallery score. */
    private static boolean scope(OfferAudit audit, List<String> out) {
        String scope = audit.scoreScope();
        boolean gallery = audit.galleryScore() != null;
        boolean full = "FULL_LISTING".equals(scope);
        if (!full && !"TEXT_ONLY".equals(scope)) {
            out.add("score_scope " + scope + " is neither TEXT_ONLY nor FULL_LISTING");
        } else if (full && !gallery) {
            out.add("score_scope FULL_LISTING needs a gallery_score");
        } else if (!full && gallery) {
            out.add("score_scope TEXT_ONLY but gallery_score " + audit.galleryScore() + " given; the text formula "
                    + "applies");
        }
        return full && gallery;
    }

    private static void formula(OfferAudit audit, boolean full, List<String> out) {
        Integer title = audit.titleScore();
        Integer description = audit.descriptionScore();
        Integer gallery = audit.galleryScore();
        if (title == null || description == null) {
            return;
        }
        long expected = full && gallery != null
                ? Math.round(0.25 * title + 0.30 * description + 0.45 * gallery)
                : Math.round(0.35 * title + 0.65 * description);
        if (Math.abs(expected - audit.qualityScore()) > 1) {
            String components = "title " + title + ", description " + description
                    + (full ? ", gallery " + gallery : "");
            out.add("quality_score " + audit.qualityScore() + " does not follow the "
                    + (full ? "FULL_LISTING" : "TEXT_ONLY") + " formula: expected " + expected + " from " + components);
        }
    }

    static String classification(int score) {
        if (score >= GOOD) {
            return "GOOD";
        }
        if (score >= MINOR) {
            return "MINOR";
        }
        return score >= NEEDS_IMPROVEMENT ? "NEEDS_IMPROVEMENT" : "REWRITE";
    }

    /** Whether the proposed title and description satisfy Allegro's rules. */
    public List<String> optimization(OfferOptimization optimization, OfferContent content) {
        List<String> out = new ArrayList<>();
        String title = optimization.proposedTitle();
        if (title != null) {
            TitleRules.violations(title).forEach(v -> out.add("proposed title: " + v));
        }
        List<OfferOptimization.Section> sections = optimization.proposedDescription();
        if (sections != null) {
            out.addAll(description(sections, content));
        }
        return out;
    }

    private List<String> description(List<OfferOptimization.Section> sections, OfferContent content) {
        List<String> out = new ArrayList<>();
        if (sections.isEmpty() || sections.size() > MAX_SECTIONS) {
            out.add("proposed description has " + sections.size() + " sections; allowed 1 to " + MAX_SECTIONS);
        }
        Set<String> galleryUrls = content.images().stream().filter(i -> !i.isInline())
                .map(OfferImage::reference).collect(Collectors.toSet());
        for (int s = 0; s < sections.size(); s++) {
            List<OfferOptimization.Item> items = sections.get(s).items();
            String where = "proposed description section " + (s + 1);
            if (items.isEmpty() || items.size() > MAX_ITEMS) {
                out.add(where + " has " + items.size() + " items; allowed 1 to " + MAX_ITEMS);
            }
            for (OfferOptimization.Item item : items) {
                out.addAll(item(where, item, galleryUrls));
            }
        }
        int bytes = bytes(sections);
        if (bytes > MAX_DESCRIPTION_BYTES) {
            out.add("proposed description has " + bytes + " bytes; allowed " + MAX_DESCRIPTION_BYTES);
        }
        return out;
    }

    private List<String> item(String where, OfferOptimization.Item item, Set<String> galleryUrls) {
        List<String> out = new ArrayList<>();
        switch (item.type()) {
            case "TEXT" -> html.violations(item.content()).forEach(v -> out.add(where + ": " + v));
            case "IMAGE" -> {
                if (!galleryUrls.contains(item.content())) {
                    out.add(where + ": image " + item.content() + " is not one of the offer's gallery URLs");
                }
            }
            default -> out.add(where + ": item type " + item.type() + " is neither TEXT nor IMAGE");
        }
        return out;
    }

    /** UTF-8 size of the description as Allegro's API receives it. */
    static int bytes(List<OfferOptimization.Section> sections) {
        String json = sections.stream()
                .map(section -> section.items().stream()
                        .map(i -> "{\"type\":" + JsonText.quote(i.type()) + ","
                                + ("IMAGE".equals(i.type()) ? "\"url\":" : "\"content\":")
                                + JsonText.quote(i.content()) + "}")
                        .collect(Collectors.joining(",", "{\"items\":[", "]}")))
                .collect(Collectors.joining(",", "{\"sections\":[", "]}"));
        return json.getBytes(StandardCharsets.UTF_8).length;
    }
}
