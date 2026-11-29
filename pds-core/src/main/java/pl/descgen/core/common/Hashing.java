package pl.descgen.core.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** SHA-256 helpers. Used for content hashes, request hashes and template fingerprints. */
public final class Hashing {

    private Hashing() {
    }

    /**
     * Appends one component of a canonical form, length-prefixed so that no delimiter inside a
     * value can make two different inputs serialise alike; null is distinct from "".
     */
    public static StringBuilder field(StringBuilder out, @Nullable String value) {
        return value == null ? out.append("-;") : out.append(value.length()).append(':').append(value).append(';');
    }

    /** Canonical form of a fact: key, number of values, each value, unit. */
    public static StringBuilder fact(StringBuilder out, String key, List<String> values, @Nullable String unit) {
        field(out, key).append(values.size()).append('#');
        values.forEach(v -> field(out, v));
        return field(out, unit).append('\n');
    }

    public static String sha256Hex(String text) {
        return sha256Hex(text.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java platform", e);
        }
    }
}
