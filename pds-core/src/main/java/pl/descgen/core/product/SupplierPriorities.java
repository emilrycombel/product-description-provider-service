package pl.descgen.core.product;

import java.util.Map;
import java.util.TreeMap;

/**
 * Trust order between suppliers: a higher number wins a conflict. Unknown suppliers count as 0.
 *
 * @param priorities priority per supplier id
 */
public record SupplierPriorities(Map<String, Integer> priorities) {

    public static final SupplierPriorities NONE = new SupplierPriorities(Map.of());

    public SupplierPriorities {
        priorities = Map.copyOf(new TreeMap<>(priorities));
    }

    public int of(String supplierId) {
        return priorities.getOrDefault(supplierId, 0);
    }
}
