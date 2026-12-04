package pl.descgen.core.port.in;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import pl.descgen.core.category.CategoryId;
import pl.descgen.core.common.ExternalId;
import pl.descgen.core.job.JobRequest;
import pl.descgen.core.job.JobTicket;
import pl.descgen.core.product.StructuredData;
import pl.descgen.core.product.StructuredDataSummary;

/** Structured data: extraction, reads and manual corrections. */
public interface StructuredDataUseCases {

    JobTicket submitExtraction(ExternalId externalId, JobRequest.Extraction request);

    StructuredData latest(ExternalId externalId);

    StructuredData version(ExternalId externalId, int version);

    /** Version history, newest first; a product without structured data is not found. */
    List<StructuredDataSummary> versions(ExternalId externalId);

    /**
     * Sets or removes facts as a new version. An empty optional removes the key.
     *
     * @param externalId product
     * @param changes    key to new values, or empty to remove
     * @return the new version
     */
    StructuredData patchFacts(ExternalId externalId, Map<String, Optional<List<String>>> changes);

    /** Sets the category as a new version and remembers the choice for similar products. */
    StructuredData setCategory(ExternalId externalId, CategoryId categoryId);

    void setGalleryUrl(ExternalId externalId, String imageId, String galleryUrl);

    Map<String, String> galleryUrls(ExternalId externalId);

    /** Gallery URLs keyed by the image ids of the given version (matched by content for older ones). */
    Map<String, String> galleryUrls(StructuredData version);
}
