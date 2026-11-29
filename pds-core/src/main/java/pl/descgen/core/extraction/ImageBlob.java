package pl.descgen.core.extraction;

import java.util.Arrays;

/** Image bytes with their media type. Defensive copies keep it immutable. */
public final class ImageBlob {

    private final byte[] bytes;
    private final String mediaType;

    public ImageBlob(byte[] bytes, String mediaType) {
        this.bytes = Arrays.copyOf(bytes, bytes.length);
        this.mediaType = mediaType;
    }

    public byte[] bytes() {
        return Arrays.copyOf(bytes, bytes.length);
    }

    public int size() {
        return bytes.length;
    }

    public String mediaType() {
        return mediaType;
    }
}
