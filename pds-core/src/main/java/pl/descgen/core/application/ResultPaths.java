package pl.descgen.core.application;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import pl.descgen.core.common.ExternalId;

/** API paths stored as job results; the REST adapter serves exactly these. */
public final class ResultPaths {

    public static final String API = "/api/v1";

    private ResultPaths() {
    }

    public static String structuredData(ExternalId id, int version) {
        return API + "/products/" + encode(id.value()) + "/structured-data/versions/" + version;
    }

    public static String description(ExternalId id, int version) {
        return API + "/products/" + encode(id.value()) + "/description/versions/" + version;
    }

    public static String offer(ExternalId offerId, int version) {
        return API + "/offers/" + encode(offerId.value()) + "/versions/" + version;
    }

    public static String categories() {
        return API + "/categories";
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
