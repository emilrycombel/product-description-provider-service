package pl.descgen.core.extraction;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Collapses the same photo sent by several suppliers: equal sha256, or a perceptual-hash distance
 * at most {@code maxDistance} bits. The largest copy is kept; every source URL is remembered.
 */
public final class ImageDeduplicator {

    public static final int DEFAULT_MAX_DISTANCE = 6;

    private final int maxDistance;

    public ImageDeduplicator(int maxDistance) {
        if (maxDistance < 0 || maxDistance > 32) {
            throw new IllegalArgumentException("maxDistance must be between 0 and 32");
        }
        this.maxDistance = maxDistance;
    }

    /**
     * An image ready for deduplication.
     *
     * @param blob        bytes
     * @param fingerprint fingerprint
     * @param sourceUrl   where it came from, null for inline images
     * @param galleryUrl  Allegro gallery URL if the caller supplied one
     * @param supplierId  supplier that sent it
     */
    public record Candidate(ImageBlob blob, ImageFingerprint fingerprint, @Nullable URI sourceUrl,
            @Nullable String galleryUrl, String supplierId) {
    }

    /**
     * A distinct image.
     *
     * @param blob        kept bytes (largest copy)
     * @param fingerprint fingerprint of the kept copy
     * @param sourceUrls  every URL it was found at
     * @param galleryUrl  first gallery URL supplied for any copy
     * @param supplierId  supplier of the first copy seen
     */
    public record Unique(ImageBlob blob, ImageFingerprint fingerprint, List<URI> sourceUrls,
            @Nullable String galleryUrl, String supplierId) {

        public Unique {
            sourceUrls = List.copyOf(sourceUrls);
        }
    }

    public List<Unique> dedupe(List<Candidate> candidates) {
        List<Group> groups = new ArrayList<>();
        for (Candidate candidate : candidates) {
            Group match = null;
            for (Group group : groups) {
                if (group.matches(candidate.fingerprint(), maxDistance)) {
                    match = group;
                    break;
                }
            }
            if (match == null) {
                groups.add(new Group(candidate));
            } else {
                match.add(candidate);
            }
        }
        return groups.stream().map(Group::toUnique).toList();
    }

    /** Mutable group of copies of one image. */
    private static final class Group {
        private Candidate best;
        private final String supplierId;
        private final Set<URI> urls = new LinkedHashSet<>();
        private @Nullable String galleryUrl;

        Group(Candidate first) {
            this.best = first;
            this.supplierId = first.supplierId();
            this.galleryUrl = first.galleryUrl();
            addUrl(first);
        }

        boolean matches(ImageFingerprint fp, int maxDistance) {
            return best.fingerprint().sha256().equals(fp.sha256()) || best.fingerprint().distanceTo(fp) <= maxDistance;
        }

        void add(Candidate candidate) {
            addUrl(candidate);
            if (galleryUrl == null) {
                galleryUrl = candidate.galleryUrl();
            }
            if (candidate.fingerprint().pixels() > best.fingerprint().pixels()) {
                best = candidate;
            }
        }

        private void addUrl(Candidate candidate) {
            URI url = candidate.sourceUrl();
            if (url != null) {
                urls.add(url);
            }
        }

        Unique toUnique() {
            return new Unique(best.blob(), best.fingerprint(), List.copyOf(urls), galleryUrl, supplierId);
        }
    }
}
