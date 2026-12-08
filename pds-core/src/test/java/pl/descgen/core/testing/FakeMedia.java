package pl.descgen.core.testing;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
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
import java.util.concurrent.atomic.AtomicReference;
import pl.descgen.core.category.CategoryRecord;
import pl.descgen.core.common.Hashing;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.extraction.ImageFingerprint;
import pl.descgen.core.port.out.CategoryDumpReader;
import pl.descgen.core.port.out.FileStaging;
import pl.descgen.core.port.out.IdGenerator;
import pl.descgen.core.port.out.ImageFetcher;
import pl.descgen.core.port.out.ImageFingerprinter;
import pl.descgen.core.port.out.SupplierDirectory;
import pl.descgen.core.product.SupplierPriorities;

/** Fakes for media, files, ids, clock and suppliers. */
public final class FakeMedia {

    private static final int CHUNK = 8192;

    private FakeMedia() {
    }

    /** Serves scripted bytes per URL; unknown URLs are "blocked". */
    public static final class Fetcher implements ImageFetcher {
        public final Map<URI, byte[]> images = new HashMap<>();

        public Fetcher with(String url, String content) {
            images.put(URI.create(url), content.getBytes(StandardCharsets.UTF_8));
            return this;
        }

        /** Hosts starting with "down." answer like a failing server. */
        @Override
        public ImageBlob fetch(URI url) {
            if (String.valueOf(url.getHost()).startsWith("down.")) {
                throw new TransientFailureException("image server answered HTTP 503 for " + url);
            }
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
        private final AtomicLong nextReference = new AtomicLong();

        @Override
        public String stage(InputStream content, long maxBytes) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[CHUNK];
            long total = 0;
            try {
                int read = content.read(buffer);
                while (read >= 0) {
                    total += read;
                    if (total > maxBytes) {
                        throw new InvalidInputException("FILE_TOO_LARGE", "too large");
                    }
                    out.write(buffer, 0, read);
                    read = content.read(buffer);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            String ref = "file-" + nextReference.getAndIncrement();
            files.put(ref, out.toByteArray());
            return ref;
        }

        @Override
        public InputStream open(String reference) {
            byte[] bytes = files.get(reference);
            if (bytes == null) {
                throw new InvalidInputException("FILE_NOT_FOUND", "staged file " + reference + " is gone");
            }
            return new ByteArrayInputStream(bytes);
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
        private final AtomicReference<Instant> now;
        private final ZoneId zone;

        public MutableClock(Instant start) {
            this(new AtomicReference<>(start), ZoneOffset.UTC);
        }

        private MutableClock(AtomicReference<Instant> now, ZoneId zone) {
            this.now = now;
            this.zone = zone;
        }

        public void advance(Duration duration) {
            now.updateAndGet(current -> current.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        /** A view in another zone that moves together with this clock. */
        @Override
        public Clock withZone(ZoneId newZone) {
            return new MutableClock(now, newZone);
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    /** Fixed priorities. */
    public static SupplierDirectory suppliers(Map<String, Integer> priorities) {
        SupplierPriorities p = new SupplierPriorities(priorities);
        return () -> p;
    }
}
