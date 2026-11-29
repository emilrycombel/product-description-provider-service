package pl.descgen.core.product;

import java.util.Set;

/** Canonical fact keys. Extraction prompts ask models to use them; anything else is still accepted. */
public final class FactKeys {

    public static final String PRODUCT_TYPE = "productType";
    public static final String BRAND = "brand";
    public static final String SERIES = "series";
    public static final String MODEL = "model";
    public static final String COMPATIBLE_MODELS = "compatibleModels";
    public static final String COLOR = "color";
    public static final String MATERIAL = "material";
    public static final String EAN = "ean";
    public static final String SKU = "sku";
    public static final String PIECES_IN_PACKAGE = "piecesInPackage";
    public static final String PACKAGE_CONTENTS = "packageContents";
    public static final String DIMENSIONS = "dimensions";
    public static final String WEIGHT = "weight";
    public static final String SPECIAL_FEATURES = "specialFeatures";
    public static final String WARNINGS = "warnings";
    public static final String MANUFACTURER = "manufacturer";
    public static final String RESPONSIBLE_PERSON_EU = "responsiblePersonEu";
    public static final String NAME = "name";

    /** Keys whose values form a list; merged by union rather than by conflict resolution. */
    public static final Set<String> MULTI_VALUED = Set.of(
            COMPATIBLE_MODELS, PACKAGE_CONTENTS, SPECIAL_FEATURES, WARNINGS, EAN);

    private FactKeys() {
    }

    public static boolean isMultiValued(String key) {
        return MULTI_VALUED.contains(key);
    }
}
