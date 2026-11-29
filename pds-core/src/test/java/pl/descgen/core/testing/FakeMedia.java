package pl.descgen.core.testing;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import pl.descgen.core.common.Hashing;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.extraction.ImageFingerprint;
import pl.descgen.core.port.out.CategoryDumpReader;
import pl.descgen.core.port.out.FileStaging;
import pl.descgen.core.port.out.IdGenerator;
import pl.descgen.core.port.out.ImageFetcher;
import pl.descgen.core.port.out.ImageFingerprinter;
import pl.descgen.core.port.out.SupplierDirectory;
import pl.descgen.core.category.CategoryRecord;
import pl.descgen.core.product.SupplierPriorities;

/** Fakes for media, files, ids, clock and suppliers. */
public final class FakeMedia {

    private FakeMedia() {
    }

    /** Serves scripted bytes per URL; unknown URLs are "blocked". */
    public static final class Fetcher implements ImageFetcher {
        public final Map<URI, byte[]> images = new HashMap<>();

        public Fetcher with(String url, String content) {
            images.put(URI.create(url), content.getBytes(StandardCharsets.UTF_8));
            return this;
        }

        @Override
        public ImageBlob fetch(URI url) {
            byte[] bytes = images.get(url);
            if (bytes == null) {
                throw new InvalidInputException("IMAGE_BLOCKED", "blocked: " + url);
            }
            return new ImageBlob(bytes, "image/jpeg");
        }

        @Override
        public ImageBlob fromBase64(String base64, String mediaType) {
            return new ImageBlob(Base64.getDecoder().decode(base64), mediaType);
        }
    }

    /**
     * Fingerprint from content: "same:X" texts share a perceptual hash, sizes come from length.
     */
    public static final class Fingerprinter implements ImageFingerprinter {
        @Override
        public ImageFingerprint fingerprint(ImageBlob image) {
            String text = new String(image.bytes(), StandardCharsets.UTF_8);
            String group = text.contains(":") ? text.substring(0, text.indexOf(':')) : text;
            return new ImageFingerprint(Hashing.sha256Hex(image.bytes()), group.hashCode(), text.length(), 10);
        }
    }

    /** Files in memory. */
    public static final class Staging implements FileStaging {
        public final Map<String, byte[]> files = new HashMap<>();

        @Override
        public String stage(InputStream content, long maxBytes) {
            try {
                byte[] bytes = content.readAllBytes();
                if (bytes.length > maxBytes) {
                    throw new InvalidInputException("FILE_TOO_LARGE", "too large");
                }
                String ref = "file-" + files.size();
                files.put(ref, bytes);
                return ref;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public InputStream open(String reference) {
            return new ByteArrayInputStream(files.getOrDefault(reference, new byte[0]));
        }

        @Override
        public void delete(String reference) {
            files.remove(reference);
        }
    }

    /** Returns scripted records regardless of input. */
    public static final class DumpReader implements CategoryDumpReader {
        public List<CategoryRecord> records = List.of();

        @Override
        public List<CategoryRecord> read(InputStream in) {
            return records;
        }
    }

    /** Sequential UUIDs. */
    public static final class SequentialIds implements IdGenerator {
        private final AtomicLong next = new AtomicLong(1);

        @Override
        public UUID newId() {
            return new UUID(0, next.getAndIncrement());
        }
    }

    /** A clock tests can move. */
    public static final class MutableClock extends Clock {
        private Instant now;

        public MutableClock(Instant start) {
            this.now = start;
        }

        public void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** Fixed priorities. */
    public static SupplierDirectory suppliers(Map<String, Integer> priorities) {
        SupplierPriorities p = new SupplierPriorities(priorities);
        return () -> p;
    }
}
