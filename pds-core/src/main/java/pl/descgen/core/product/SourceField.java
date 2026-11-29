package pl.descgen.core.product;

/** Where in a source a fact was read. */
public enum SourceField {
    TITLE,
    DESCRIPTION,
    IMAGE,
    MANUAL;

    public boolean isText() {
        return this != IMAGE;
    }
}
