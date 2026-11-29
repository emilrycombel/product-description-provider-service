package pl.descgen.core.description;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import pl.descgen.core.product.FactKeys;
import pl.descgen.core.product.ProductImage;
import pl.descgen.core.product.StructuredData;

/**
 * Every rule a description must meet before it is stored. The model is asked to follow the same
 * rules; this class is the enforcement.
 */
public final class DescriptionValidator {

    public static final int MAX_SECTIONS = 100;
    public static final int MAX_GPSR_CHARS = 5_000;
    private static final Pattern HTML_TAG = Pattern.compile("<\\s*/?\\s*[A-Za-z]");
    private static final Pattern EAN_LIKE = Pattern.compile("(?<!\\d)(\\d{13}|\\d{8})(?!\\d)");
    /** "SKU:" followed by its value; formatting tags around label or value are skipped. */
    private static final Pattern SKU_LABEL = Pattern.compile("SKU:\\s*(?:</?b>\\s*)*([^<\\s]+)");

    private final HtmlPolicy htmlPolicy = new HtmlPolicy();
    private final AllegroDescriptionRenderer allegro = new AllegroDescriptionRenderer();

    public List<String> validate(DescriptionDraft draft, StructuredData data, Map<String, String> galleryUrls) {
        List<String> out = new ArrayList<>(TitleRules.violations(draft.title()));
        List<DescriptionSection> sections = draft.sections();
        if (sections.isEmpty() || sections.size() > MAX_SECTIONS) {
            out.add("description must have 1 to " + MAX_SECTIONS + " sections, has " + sections.size());
        }
        Set<String> keys = new HashSet<>();
        for (int s = 0; s < sections.size(); s++) {
            DescriptionSection section = sections.get(s);
            String where = "section " + (s + 1) + " (" + section.sectionKey() + ")";
            if (!keys.add(section.sectionKey())) {
                out.add(where + ": duplicate section key");
            }
            validateItems(section, where, data, out);
        }
        int bytes = allegro.estimatedBytes(sections, galleryUrls);
        if (bytes > AllegroDescriptionRenderer.MAX_BYTES) {
            out.add("description is " + bytes + " bytes; limit " + AllegroDescriptionRenderer.MAX_BYTES);
        }
        validateGpsr(draft.gpsr(), out);
        validateIdentifiers(sections, data, out);
        return out;
    }

    private void validateItems(DescriptionSection section, String where, StructuredData data, List<String> out) {
        int count = section.items().size();
        if (count < 1 || count > 2) {
            out.add(where + ": must have 1 or 2 items, has " + count);
        }
        for (DescriptionItem item : section.items()) {
            if (item instanceof DescriptionItem.Text text) {
                if (text.html().isBlank()) {
                    out.add(where + ": empty text item");
                }
                htmlPolicy.violations(text.html()).forEach(v -> out.add(where + ": " + v));
            } else if (item instanceof DescriptionItem.Image image) {
                Optional<ProductImage> known = data.image(image.imageId());
                if (known.isEmpty()) {
                    out.add(where + ": unknown image " + image.imageId());
                } else if (!known.get().allowedInDescription()) {
                    out.add(where + ": image " + image.imageId() + " is not allowed in the description");
                }
            }
        }
    }

    private static void validateGpsr(Gpsr gpsr, List<String> out) {
        String text = gpsr.safetyInformationPl();
        if (HTML_TAG.matcher(text).find()) {
            out.add("gpsr.safety_information_pl must be plain text without HTML");
        }
        if (text.length() > MAX_GPSR_CHARS) {
            out.add("gpsr.safety_information_pl has " + text.length() + " characters; limit " + MAX_GPSR_CHARS);
        }
    }

    private static void validateIdentifiers(List<DescriptionSection> sections, StructuredData data,
            List<String> out) {
        Set<String> eans = new HashSet<>(data.values(FactKeys.EAN));
        Optional<String> sku = data.firstValue(FactKeys.SKU);
        for (DescriptionSection section : sections) {
            for (DescriptionItem.Text text : section.texts()) {
                checkEans(text.html(), eans, out);
                checkSkus(text.html(), sku, out);
            }
        }
    }

    private static void checkEans(String html, Set<String> eans, List<String> out) {
        Matcher ean = EAN_LIKE.matcher(html);
        while (ean.find()) {
            if (!eans.contains(ean.group(1))) {
                out.add("EAN-like number " + ean.group(1) + " in the description is not in the data");
            }
        }
    }

    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static void checkSkus(String html, Optional<String> sku, List<String> out) {
        Matcher label = SKU_LABEL.matcher(html);
        while (label.find()) {
            String written = label.group(1);
            // the description is HTML: compare with the SKU escaped the way the renderer escapes text
            if (sku.isEmpty() || !escapeHtml(sku.get()).equals(written)) {
                out.add("SKU '" + written + "' in the description does not match the data");
            }
        }
    }
}
