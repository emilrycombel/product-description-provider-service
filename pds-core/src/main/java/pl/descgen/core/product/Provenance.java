package pl.descgen.core.product;

import org.jspecify.annotations.Nullable;

/**
 * Where a value came from.
 *
 * @param supplierId supplier that sent the source, or "manual"
 * @param field      part of the source
 * @param imageId    image id when {@code field} is IMAGE
 * @param snippet    short quote of the source text, for reviewers
 * @param language   language of the source, BCP 47, when known
 */
public record Provenance(String supplierId, SourceField field, @Nullable String imageId, @Nullable String snippet,
        @Nullable String language) {

    static final int MAX_SNIPPET = 200;

    public Provenance {
        if (snippet != null && snippet.length() > MAX_SNIPPET) {
            snippet = snippet.substring(0, MAX_SNIPPET);
        }
    }

    public static Provenance manual() {
        return new Provenance("manual", SourceField.MANUAL, null, null, null);
    }
}
