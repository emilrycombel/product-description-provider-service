package pl.descgen.core.extraction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExtractionHelpersTest {

    private static ImageDeduplicator.Candidate candidate(String sha, long phash, int width, String url,
            String gallery) {
        return new ImageDeduplicator.Candidate(new ImageBlob(new byte[] {1, 2}, "image/jpeg"),
                new ImageFingerprint(sha, phash, width, 100), URI.create(url), gallery, "s");
    }

    @Test
    void dedupesByHashAndPerceptualDistanceKeepingTheLargestCopy() {
        ImageDeduplicator deduplicator = new ImageDeduplicator(ImageDeduplicator.DEFAULT_MAX_DISTANCE);

        List<ImageDeduplicator.Unique> unique = deduplicator.dedupe(List.of(
                candidate("a", 0b1111L, 100, "https://x/1.jpg", null),
                candidate("b", 0b1110L, 400, "https://y/1.jpg", "https://gallery/1.jpg"),
                candidate("a", 0b1111L, 100, "https://x/1.jpg", null),
                candidate("c", 0xFFFF_FFFFL, 50, "https://z/2.jpg", null)));

        assertThat(unique).hasSize(2);
        assertThat(unique.get(0).fingerprint().width()).isEqualTo(400);
        assertThat(unique.get(0).sourceUrls()).containsExactly(URI.create("https://x/1.jpg"),
                URI.create("https://y/1.jpg"));
        assertThat(unique.get(0).galleryUrl()).isEqualTo("https://gallery/1.jpg");
    }

    @Test
    void validatesDistanceAndCopiesBytes() {
        assertThatThrownBy(() -> new ImageDeduplicator(33)).isInstanceOf(IllegalArgumentException.class);
        byte[] bytes = {1};
        ImageBlob blob = new ImageBlob(bytes, "image/png");
        bytes[0] = 9;
        assertThat(blob.bytes()).containsExactly(1);
        assertThat(blob.size()).isEqualTo(1);
        assertThat(new ImageFingerprint("a", 0, 10, 20).pixels()).isEqualTo(200);
    }

    @Test
    void attributesOfInterestDependOnProductType() {
        assertThat(AttributeCatalog.forProductType("Tempered glass screen protector"))
                .contains("hardness", "applicator", "brand").doesNotContain("capacityMah");
        assertThat(AttributeCatalog.forProductType("power bank 20000 mAh")).contains("capacityMah");
        assertThat(AttributeCatalog.forProductType("umbrella")).contains("material", "ean");
    }
}
