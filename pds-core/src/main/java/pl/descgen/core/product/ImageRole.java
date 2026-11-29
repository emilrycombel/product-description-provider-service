package pl.descgen.core.product;

/** What an image shows, as classified by the vision model. */
public enum ImageRole {
    PRODUCT_ONLY,
    PRODUCT_ON_DEVICE,
    PACKAGING,
    INFOGRAPHIC,
    LIFESTYLE,
    SIZE_CHART,
    UNRELATED;

    /** Images that may appear in a description. */
    public boolean usableInDescription() {
        return this != UNRELATED;
    }
}
