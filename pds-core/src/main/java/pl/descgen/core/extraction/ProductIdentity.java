package pl.descgen.core.extraction;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.common.InvalidInputException;

/**
 * What the product is, decided from the titles before anything else. It is the subject hint given
 * to every image call, which keeps context objects (the phone under a screen protector) out.
 *
 * @param productType        short English type, e.g. "tempered glass screen protector"
 * @param brand              brand, if known
 * @param series             series or product line, if known
 * @param categoryKeywordsPl Polish phrases a buyer would use for the category, e.g. "szkło hartowane";
 *                           supplier titles are often in other languages while Allegro categories are Polish
 */
public record ProductIdentity(String productType, @Nullable String brand, @Nullable String series,
        List<String> categoryKeywordsPl) {

    public ProductIdentity {
        Objects.requireNonNull(productType, "productType");
        if (productType.isBlank()) {
            throw new InvalidInputException("productType must not be blank");
        }
        categoryKeywordsPl = List.copyOf(categoryKeywordsPl);
    }

    public ProductIdentity(String productType, @Nullable String brand, @Nullable String series) {
        this(productType, brand, series, List.of());
    }

    /** Polish text for category search: the keywords, or the type when the model gave none. */
    public String searchText() {
        return categoryKeywordsPl.isEmpty() ? productType : String.join(" ", categoryKeywordsPl);
    }

    /** Key used to remember manual category choices for similar products. */
    public String memoryKey() {
        return (nullToEmpty(brand) + "|" + nullToEmpty(series) + "|" + productType).toLowerCase(Locale.ROOT).strip();
    }

    private static String nullToEmpty(@Nullable String value) {
        return value == null ? "" : value.strip();
    }
}
