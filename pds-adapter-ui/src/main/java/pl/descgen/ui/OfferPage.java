package pl.descgen.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.RawJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Display models of the audit and optimization answers. The answers are model output, so every field is
 * read defensively: a missing field is empty, and an object where text belongs is shown as compact JSON.
 */
final class OfferPage {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private OfferPage() {
    }

    /**
     * The audit as shown.
     *
     * @param statuses              factual, GPSR, search data and confidence statuses
     * @param titleSubscores        title subscores by name
     * @param descriptionSubscores  description subscores by name
     * @param feedback              title, description and gallery feedback
     * @param issues                top issues
     * @param images                per-image audit
     * @param briefs                improvement briefs: title, description, gallery
     */
    record Audit(Map<String, String> statuses, Map<String, String> titleSubscores,
            Map<String, String> descriptionSubscores, Map<String, String> feedback, List<Map<String, String>> issues,
            List<Map<String, String>> images, Map<String, List<String>> briefs) {
    }

    /**
     * The optimization as shown.
     *
     * @param statuses        keyword evidence, title experiment and GPSR statuses
     * @param titleCandidates candidate titles with their scores
     * @param changeSummary   description change summary
     * @param imageActions    per-image actions
     * @param lists           manual checks and validation warnings
     */
    record Optimization(Map<String, String> statuses, List<Map<String, String>> titleCandidates,
            String changeSummary, List<Map<String, String>> imageActions, Map<String, List<String>> lists) {
    }

    static Audit audit(RawJson result) {
        JsonNode root = MAPPER.readTree(result.json());
        Map<String, String> statuses = fields(root, "confidence", "factual_status", "gpsr_status",
                "search_data_status", "gallery_review_status");
        Map<String, String> feedback = fields(root, "title_feedback", "description_feedback", "gallery_feedback");
        Map<String, List<String>> briefs = new LinkedHashMap<>();
        briefs.put("Title", texts(root.get("title_improvement_brief")));
        briefs.put("Description", texts(root.get("description_improvement_brief")));
        briefs.put("Gallery", texts(root.get("gallery_improvement_brief")));
        briefs.put("Keyword observations", texts(root.get("keyword_observations")));
        return new Audit(statuses, entries(root.get("title_subscores")), entries(root.get("description_subscores")),
                feedback, rows(root.get("issues"), "severity", "verification", "field", "code", "evidence",
                        "explanation", "recommendation"),
                rows(root.get("images"), "position", "url", "inspection_status", "image_score", "fidelity_status",
                        "recommended_action", "issues", "editing_brief"),
                briefs);
    }

    static Optimization optimization(RawJson result) {
        JsonNode root = MAPPER.readTree(result.json());
        Map<String, List<String>> lists = new LinkedHashMap<>();
        lists.put("Manual checks", texts(root.get("manual_checks")));
        lists.put("Validation warnings", texts(root.get("validation_warnings")));
        return new Optimization(fields(root, "keyword_evidence_status", "title_experiment_required", "gpsr_action"),
                rows(root.get("title_candidates"), "candidate", "title", "char_count", "search_fit_score",
                        "evidence_level", "verified_keyword_coverage", "explanation", "baseline", "is_baseline"),
                text(root.get("description_change_summary")),
                rows(root.get("image_actions"), "position", "url", "action", "reason", "desired_result",
                        "editing_prompt", "verification_checks", "manual_approval_required"),
                lists);
    }

    private static Map<String, String> fields(JsonNode root, String... names) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String name : names) {
            String value = text(root.get(name));
            if (!value.isEmpty()) {
                out.put(name, value);
            }
        }
        return out;
    }

    private static Map<String, String> entries(@Nullable JsonNode node) {
        Map<String, String> out = new LinkedHashMap<>();
        if (node != null && node.isObject()) {
            node.properties().forEach(e -> out.put(e.getKey(), text(e.getValue())));
        }
        return out;
    }

    /** Rows of an array of objects, with the given columns where present; other entries become one cell. */
    private static List<Map<String, String>> rows(@Nullable JsonNode node, String... columns) {
        List<Map<String, String>> out = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return out;
        }
        for (JsonNode element : node) {
            Map<String, String> row = new LinkedHashMap<>();
            if (element.isObject()) {
                for (String column : columns) {
                    String value = text(element.get(column));
                    if (!value.isEmpty()) {
                        row.put(column, value);
                    }
                }
            } else {
                row.put(columns[0], text(element));
            }
            out.add(row);
        }
        return out;
    }

    private static List<String> texts(@Nullable JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node == null || node.isNull()) {
            return out;
        }
        if (node.isArray()) {
            node.forEach(element -> out.add(text(element)));
        } else {
            out.add(text(node));
        }
        return out;
    }

    static String text(@Nullable JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "";
        }
        return node.isValueNode() ? node.asString() : MAPPER.writeValueAsString(node);
    }
}
