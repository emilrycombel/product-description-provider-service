package pl.descgen.media;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HexFormat;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import pl.descgen.core.common.Hashing;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.extraction.ImageFingerprint;
import pl.descgen.core.port.out.ImageFingerprinter;

/**
 * SHA-256 plus a 64-bit difference hash (9x8 grayscale, compare horizontal neighbours). Resizes and
 * recompressions of the same photo land a few bits apart. Dimensions are read before decoding, so
 * a decompression bomb is refused without allocating it. Undecodable formats still get a content
 * hash; their perceptual hash is derived from it, so they only dedupe exactly.
 */
public final class DifferenceHashFingerprinter implements ImageFingerprinter {

    private static final int HASH_WIDTH = 9;
    private static final int HASH_HEIGHT = 8;

    private final long maxPixels;

    public DifferenceHashFingerprinter(long maxPixels) {
        this.maxPixels = maxPixels;
    }

    @Override
    public ImageFingerprint fingerprint(ImageBlob image) {
        byte[] bytes = image.bytes();
        String sha = Hashing.sha256Hex(bytes);
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = in == null ? null : ImageIO.getImageReaders(in);
            if (readers == null || !readers.hasNext()) {
                return fallback(sha);
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if ((long) width * height > maxPixels) {
                    throw new InvalidInputException("IMAGE_TOO_LARGE",
                            "image has " + width + "x" + height + " pixels; limit " + maxPixels);
                }
                BufferedImage decoded = reader.read(0);
                return new ImageFingerprint(sha, differenceHash(decoded), width, height);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            return fallback(sha);
        }
    }

    static long differenceHash(BufferedImage source) {
        BufferedImage small = new BufferedImage(HASH_WIDTH, HASH_HEIGHT, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = small.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, HASH_WIDTH, HASH_HEIGHT, null);
        } finally {
            g.dispose();
        }
        long hash = 0;
        for (int y = 0; y < HASH_HEIGHT; y++) {
            for (int x = 0; x < HASH_WIDTH - 1; x++) {
                int left = small.getRaster().getSample(x, y, 0);
                int right = small.getRaster().getSample(x + 1, y, 0);
                hash = hash << 1 | (left > right ? 1 : 0);
            }
        }
        return hash;
    }

    private static ImageFingerprint fallback(String sha) {
        long pseudo = ByteBuffer.wrap(HexFormat.of().parseHex(sha.substring(0, 16))).getLong();
        return new ImageFingerprint(sha, pseudo, 0, 0);
    }
}
