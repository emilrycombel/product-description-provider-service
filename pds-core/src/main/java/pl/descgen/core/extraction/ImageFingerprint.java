package pl.descgen.core.extraction;

/**
 * Identity of an image for deduplication.
 *
 * @param sha256         exact content hash
 * @param perceptualHash 64-bit difference hash; near-identical images differ in few bits
 * @param width          pixels
 * @param height         pixels
 */
public record ImageFingerprint(String sha256, long perceptualHash, int width, int height) {

    public long pixels() {
        return (long) width * height;
    }

    public int distanceTo(ImageFingerprint other) {
        return Long.bitCount(perceptualHash ^ other.perceptualHash);
    }
}
