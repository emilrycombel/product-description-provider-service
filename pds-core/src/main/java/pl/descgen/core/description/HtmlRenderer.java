package pl.descgen.core.description;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * Standalone HTML fragment of a description: the same whitelisted HTML, images as {@code <img>},
 * two-item sections as a two-column row. Emoji come only from the content itself.
 */
public final class HtmlRenderer {

    /**
     * Renders the fragment.
     *
     * @param sections  sections
     * @param language  BCP 47 tag, written as {@code lang}
     * @param imageUrls display URL per image id (gallery URL, else a source URL)
     * @return HTML fragment
     */
    public String render(List<DescriptionSection> sections, String language, Map<String, URI> imageUrls) {
        StringBuilder html = new StringBuilder(4096)
                .append("<article lang=\"").append(escapeAttribute(language)).append("\" class=\"pds-description\">\n");
        for (DescriptionSection section : sections) {
            boolean twoColumns = section.items().size() == 2;
            html.append(twoColumns
                    ? "<section style=\"display:flex;gap:24px;align-items:center\">"
                    : "<section>");
            for (DescriptionItem item : section.items()) {
                if (twoColumns) {
                    html.append("<div style=\"flex:1\">");
                }
                if (item instanceof DescriptionItem.Text text) {
                    html.append(text.html());
                } else if (item instanceof DescriptionItem.Image image) {
                    URI url = imageUrls.get(image.imageId());
                    html.append("<img src=\"").append(url == null ? "" : escapeAttribute(url.toString()))
                            .append("\" alt=\"\" style=\"max-width:100%\" data-image-id=\"")
                            .append(escapeAttribute(image.imageId())).append("\">");
                }
                if (twoColumns) {
                    html.append("</div>");
                }
            }
            html.append("</section>\n");
        }
        return html.append("</article>\n").toString();
    }

    static String escapeAttribute(String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
