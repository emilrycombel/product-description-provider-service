package pl.descgen.core.port.out;

import java.util.Map;
import pl.descgen.core.common.ExternalId;

/** Allegro gallery URLs registered by the caller, per product image. */
public interface GalleryUrlRepository {

    void set(ExternalId externalId, String imageId, String galleryUrl);

    Map<String, String> findAll(ExternalId externalId);

    /** Replaces every mapping of the product at once (image ids are per structured-data version). */
    void replaceAll(ExternalId externalId, Map<String, String> galleryUrls);
}
