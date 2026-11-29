package pl.descgen.core.template;

import java.util.Set;
import java.util.TreeSet;
import pl.descgen.core.product.FactKeys;

/** Shipped default variant keys: what differs between products of one collection. */
public final class VariantKeys {

    public static final Set<String> DEFAULTS = Set.of(
            FactKeys.COMPATIBLE_MODELS, FactKeys.COLOR, FactKeys.EAN, FactKeys.SKU, FactKeys.DIMENSIONS,
            FactKeys.WEIGHT, FactKeys.PIECES_IN_PACKAGE);

    /** Keys never part of a fingerprint: they name the individual product. */
    static final Set<String> ALWAYS_EXCLUDED = Set.of(FactKeys.NAME, FactKeys.MODEL);

    private VariantKeys() {
    }

    public static Set<String> normalize(Set<String> keys) {
        TreeSet<String> out = new TreeSet<>();
        for (String key : keys) {
            String k = key.strip();
            if (!k.isEmpty()) {
                out.add(k);
            }
        }
        return Set.copyOf(out);
    }
}
