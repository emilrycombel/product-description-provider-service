package pl.descgen.core.extraction;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Attributes a vision model should look for, by product type. Anything outside the list is ignored,
 * which is the second guard (after the subject hint) against describing the wrong object.
 */
public final class AttributeCatalog {

    private static final List<String> COMMON = List.of("brand", "model", "color", "piecesInPackage",
            "packageContents", "ean", "warnings");

    private static final Map<String, List<String>> BY_KEYWORD = new LinkedHashMap<>();

    static {
        BY_KEYWORD.put("screen protector", List.of("hardness", "thicknessMm", "edgeType", "privacyFilter",
                "applicator", "oleophobicCoating", "antiReflection", "material", "compatibleModels"));
        // before "glass": a "glass phone case" is a case, not a screen protector
        BY_KEYWORD.put("case", List.of("material", "magsafeRing", "cameraLip", "raisedEdges", "kickstand",
                "strap", "finish", "compatibleModels"));
        BY_KEYWORD.put("glass", List.of("hardness", "thicknessMm", "edgeType", "privacyFilter", "applicator",
                "oleophobicCoating", "material", "compatibleModels"));
        BY_KEYWORD.put("film", List.of("material", "thicknessMm", "selfHealing", "applicator", "compatibleModels"));
        BY_KEYWORD.put("power bank", List.of("capacityMah", "capacityWh", "outputPorts", "maxOutputW",
                "totalOutputW", "inputPorts", "display", "wireless", "dimensions", "weight"));
        BY_KEYWORD.put("charger", List.of("maxOutputW", "outputPorts", "protocols", "cableIncluded", "plugType"));
        BY_KEYWORD.put("cable", List.of("connectorA", "connectorB", "lengthM", "maxPowerW", "dataSpeed",
                "braided"));
        BY_KEYWORD.put("bag", List.of("material", "capacityL", "pockets", "strap", "closure", "dimensions"));
    }

    private AttributeCatalog() {
    }

    public static List<String> forProductType(String productType) {
        String type = productType.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, List<String>> entry : BY_KEYWORD.entrySet()) {
            if (type.contains(entry.getKey())) {
                return concat(entry.getValue());
            }
        }
        return concat(List.of("material", "dimensions", "weight", "specialFeatures"));
    }

    private static List<String> concat(List<String> specific) {
        return java.util.stream.Stream.concat(specific.stream(), COMMON.stream()).distinct().toList();
    }
}
