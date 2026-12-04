package pl.descgen.core.port.in;

import java.util.Map;
import pl.descgen.core.description.Description;

/**
 * A description with what clients need beside it.
 *
 * @param description                 the stored description
 * @param stale                       a newer structured-data version exists
 * @param latestStructuredDataVersion newest structured-data version
 * @param galleryUrls                 registered gallery URL per image id
 * @param versionCount                number of description versions; the newest is this number
 */
public record DescriptionView(Description description, boolean stale, int latestStructuredDataVersion,
        Map<String, String> galleryUrls, int versionCount) {

    public DescriptionView {
        galleryUrls = Map.copyOf(galleryUrls);
    }
}
