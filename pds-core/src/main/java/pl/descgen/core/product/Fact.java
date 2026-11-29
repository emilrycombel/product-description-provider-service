package pl.descgen.core.product;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A merged attribute of the product.
 *
 * @param key        canonical key
 * @param values     one value, or several for multi-valued keys
 * @param unit       unit, if any
 * @param provenance every source that supports it
 * @param confidence 0.0 to 1.0; higher when several suppliers agree
 */
public record Fact(String key, List<String> values, @Nullable String unit, List<Provenance> provenance,
        double confidence) {

    public Fact {
        values = List.copyOf(values);
        provenance = List.copyOf(provenance);
    }

    public String firstValue() {
        return values.get(0);
    }

    /** Values joined for display; multi-valued facts use ", ". */
    public String displayValue() {
        String joined = String.join(", ", values);
        return unit == null ? joined : joined + " " + unit;
    }
}
