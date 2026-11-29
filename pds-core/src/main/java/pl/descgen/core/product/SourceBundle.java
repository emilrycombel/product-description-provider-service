package pl.descgen.core.product;

import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;

/**
 * Everything one supplier sent about a product.
 *
 * @param supplierId   supplier identifier, used for priorities and provenance
 * @param language     language hint, BCP 47, or null to let the model detect it
 * @param titles       product titles
 * @param descriptions free-text or HTML descriptions
 * @param images       images
 */
public record SourceBundle(String supplierId, @Nullable String language, List<String> titles,
        List<String> descriptions, List<SourceImage> images) {

    static final int MAX_TEXT_CHARS = 50_000;
    static final int MAX_IMAGES = 30;

    public SourceBundle {
        Objects.requireNonNull(supplierId, "supplierId");
        if (supplierId.isBlank() || supplierId.length() > 64) {
            throw new InvalidInputException("supplierId must be 1 to 64 characters");
        }
        titles = List.copyOf(titles);
        descriptions = List.copyOf(descriptions);
        images = List.copyOf(images);
        if (titles.isEmpty() && descriptions.isEmpty() && images.isEmpty()) {
            throw new InvalidInputException("source " + supplierId + " has no titles, descriptions or images");
        }
        long chars = titles.stream().mapToLong(String::length).sum()
                + descriptions.stream().mapToLong(String::length).sum();
        if (chars > MAX_TEXT_CHARS) {
            throw new InvalidInputException("source " + supplierId + " exceeds " + MAX_TEXT_CHARS + " characters");
        }
        if (images.size() > MAX_IMAGES) {
            throw new InvalidInputException("source " + supplierId + " has more than " + MAX_IMAGES + " images");
        }
    }

    public boolean hasText() {
        return !titles.isEmpty() || !descriptions.isEmpty();
    }
}
