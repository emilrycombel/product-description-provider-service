package pl.descgen.core.description;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import pl.descgen.core.common.DomainException;
import pl.descgen.core.common.JsonText;

/**
 * Exact Allegro {@code description} JSON: {@code {"sections":[{"items":[...]}]}} and nothing else.
 * Image ids become gallery URLs; rendering refuses while any image has none.
 */
public final class AllegroDescriptionRenderer {

    public static final int MAX_BYTES = 40_000;
    /** Stand-in URL length for size checks before gallery URLs are known. */
    static final int ESTIMATED_URL_LENGTH = 120;

    /** Some images in the description have no Allegro gallery URL yet. */
    public static final class MissingGalleryUrlException extends DomainException {

        private static final long serialVersionUID = 1L;

        public MissingGalleryUrlException(List<String> imageIds) {
            super("MISSING_GALLERY_URL", "images without an Allegro gallery URL: " + String.join(", ", imageIds),
                    imageIds);
        }
    }

    public String render(List<DescriptionSection> sections, Map<String, String> galleryUrls) {
        List<String> missing = new ArrayList<>();
        for (DescriptionSection section : sections) {
            for (DescriptionItem item : section.items()) {
                if (item instanceof DescriptionItem.Image image && !galleryUrls.containsKey(image.imageId())) {
                    missing.add(image.imageId());
                }
            }
        }
        if (!missing.isEmpty()) {
            throw new MissingGalleryUrlException(missing);
        }
        return write(sections, galleryUrls, false);
    }

    /** UTF-8 size the rendered JSON will have, using stand-in URLs where needed. */
    public int estimatedBytes(List<DescriptionSection> sections, Map<String, String> galleryUrls) {
        return write(sections, galleryUrls, true).getBytes(StandardCharsets.UTF_8).length;
    }

    private static String write(List<DescriptionSection> sections, Map<String, String> galleryUrls,
            boolean estimate) {
        StringBuilder json = new StringBuilder(4096).append("{\"sections\":[");
        for (int s = 0; s < sections.size(); s++) {
            json.append(s == 0 ? "" : ",").append("{\"items\":[");
            List<DescriptionItem> items = sections.get(s).items();
            for (int i = 0; i < items.size(); i++) {
                json.append(i == 0 ? "" : ",");
                DescriptionItem item = items.get(i);
                if (item instanceof DescriptionItem.Text text) {
                    json.append("{\"type\":\"TEXT\",\"content\":").append(JsonText.quote(text.html())).append('}');
                } else if (item instanceof DescriptionItem.Image image) {
                    String url = galleryUrls.get(image.imageId());
                    if (url == null && estimate) {
                        url = "x".repeat(ESTIMATED_URL_LENGTH);
                    }
                    json.append("{\"type\":\"IMAGE\",\"url\":").append(JsonText.quote(String.valueOf(url))).append('}');
                }
            }
            json.append("]}");
        }
        return json.append("]}").toString();
    }
}
