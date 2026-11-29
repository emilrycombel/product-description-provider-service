package pl.descgen.core.product;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Gallery URLs are stored for the image ids of the latest structured-data version. Image ids are
 * positional per version, so an older version's {@code img-1} may be a different picture; its
 * URLs are therefore matched by image content (sha256), never by id.
 */
public final class GalleryUrls {

    private GalleryUrls() {
    }

    /**
     * Gallery URLs keyed by the image ids of {@code version}.
     *
     * @param version    the structured-data version a description was written from
     * @param latest     the latest version, whose ids the stored mapping uses
     * @param latestUrls the stored mapping
     */
    public static Map<String, String> forVersion(StructuredData version, StructuredData latest,
            Map<String, String> latestUrls) {
        if (version.version() == latest.version()) {
            return latestUrls;
        }
        Map<String, String> urlBySha = new HashMap<>();
        latest.images().forEach(image -> {
            String url = latestUrls.get(image.id());
            if (url != null) {
                urlBySha.put(image.sha256(), url);
            }
        });
        Map<String, String> out = new LinkedHashMap<>();
        version.images().forEach(image -> {
            String url = urlBySha.get(image.sha256());
            if (url != null) {
                out.put(image.id(), url);
            }
        });
        return Map.copyOf(out);
    }
}
