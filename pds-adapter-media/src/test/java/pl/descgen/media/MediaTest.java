package pl.descgen.media;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.extraction.ImageFingerprint;

@WireMockTest
class MediaTest {

    private static byte[] png(int width, int height, boolean gradient) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        for (int x = 0; x < width; x++) {
            g.setColor(gradient ? new Color(255 - x * 255 / width, 80, 200) : Color.WHITE);
            g.drawLine(x, 0, x, height);
        }
        g.dispose();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static SafeImageFetcher open() {
        return new SafeImageFetcher(new SafeImageFetcher.Settings(1_000_000, Duration.ofSeconds(5), true));
    }

    @Test
    void fetchesImagesAndFollowsSameHostRedirects(WireMockRuntimeInfo wm) {
        byte[] png = png(40, 30, true);
        stubFor(get(urlEqualTo("/a.png")).willReturn(aResponse().withStatus(301).withHeader("Location", "/b.png")));
        stubFor(get(urlEqualTo("/b.png")).willReturn(aResponse().withHeader("Content-Type", "image/png")
                .withBody(png)));

        ImageBlob blob = open().fetch(URI.create(wm.getHttpBaseUrl() + "/a.png"));

        assertThat(blob.mediaType()).isEqualTo("image/png");
        assertThat(blob.bytes()).isEqualTo(png);
    }

    @Test
    void refusesBadResponses(WireMockRuntimeInfo wm) {
        SafeImageFetcher fetcher = open();
        stubFor(get(urlEqualTo("/html")).willReturn(aResponse().withHeader("Content-Type", "text/html").withBody("x")));
        stubFor(get(urlEqualTo("/gone")).willReturn(aResponse().withStatus(404)));
        stubFor(get(urlEqualTo("/busy")).willReturn(aResponse().withStatus(503)));
        stubFor(get(urlEqualTo("/big")).willReturn(aResponse().withBody(new byte[1_000_001])));
        stubFor(get(urlEqualTo("/away")).willReturn(aResponse().withStatus(302)
                .withHeader("Location", "http://example.org/x.png")));
        stubFor(get(urlEqualTo("/nowhere")).willReturn(aResponse().withStatus(302)));
        stubFor(get(urlEqualTo("/loop")).willReturn(aResponse().withStatus(302).withHeader("Location", "/loop")));
        stubFor(get(urlEqualTo("/raw")).willReturn(aResponse().withBody(new byte[] {1})));
        String base = wm.getHttpBaseUrl();

        assertThatThrownBy(() -> fetcher.fetch(URI.create(base + "/html"))).hasMessageContaining("not an image");
        assertThatThrownBy(() -> fetcher.fetch(URI.create(base + "/gone"))).hasMessageContaining("HTTP 404");
        assertThatThrownBy(() -> fetcher.fetch(URI.create(base + "/busy")))
                .isInstanceOf(TransientFailureException.class);
        assertThatThrownBy(() -> fetcher.fetch(URI.create(base + "/big"))).hasMessageContaining("exceeds");
        assertThatThrownBy(() -> fetcher.fetch(URI.create(base + "/away"))).hasMessageContaining("another host");
        assertThatThrownBy(() -> fetcher.fetch(URI.create(base + "/nowhere"))).hasMessageContaining("Location");
        assertThatThrownBy(() -> fetcher.fetch(URI.create(base + "/loop"))).hasMessageContaining("too many redirects");
        assertThat(fetcher.fetch(URI.create(base + "/raw")).mediaType()).isEqualTo("image/jpeg");
    }

    @Test
    @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // the addresses are what is under test
    void blocksNonPublicTargetsAndBadUrls() throws UnknownHostException {
        SafeImageFetcher strict = new SafeImageFetcher(new SafeImageFetcher.Settings(10, Duration.ofSeconds(1), false),
                host -> {
                    if ("nowhere.invalid".equals(host)) {
                        throw new UnknownHostException(host);
                    }
                    return List.of(InetAddress.ofLiteral("metadata".equals(host) ? "169.254.169.254" : "10.0.0.5"));
                });

        assertThatThrownBy(() -> strict.fetch(URI.create("http://metadata/latest")))
                .isInstanceOfSatisfying(InvalidInputException.class,
                        e -> assertThat(e.code()).isEqualTo("IMAGE_BLOCKED"));
        assertThatThrownBy(() -> strict.fetch(URI.create("http://intranet/x.png"))).hasMessageContaining("non-public");
        assertThatThrownBy(() -> strict.fetch(URI.create("ftp://x/y.png"))).hasMessageContaining("only http");
        assertThatThrownBy(() -> strict.fetch(URI.create("file:///etc/passwd"))).hasMessageContaining("only http");
        assertThatThrownBy(() -> strict.fetch(URI.create("http:///x"))).hasMessageContaining("no host");
        assertThatThrownBy(() -> strict.fetch(URI.create("http://nowhere.invalid/x"))).hasMessageContaining("unknown");
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("100.64.1.1"))).isTrue();
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("0.1.2.3"))).isTrue();
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("fd00::1"))).isTrue();
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("::1"))).isTrue();
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("8.8.8.8"))).isFalse();
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("2001:4860:4860::8888"))).isFalse();
    }

    @Test
    void decodesInlineImagesWithinLimits() {
        SafeImageFetcher fetcher = new SafeImageFetcher(new SafeImageFetcher.Settings(4, Duration.ofSeconds(1), false));

        assertThat(fetcher.fromBase64("AQID", "image/png").bytes()).containsExactly(1, 2, 3);
        assertThatThrownBy(() -> fetcher.fromBase64("!!!", "image/png")).hasMessageContaining("base64");
        assertThatThrownBy(() -> fetcher.fromBase64(Base64.getEncoder().encodeToString(new byte[5]), "image/png"))
                .hasMessageContaining("exceeds");
        // far too long to be within the limit: refused before decoding
        assertThatThrownBy(() -> fetcher.fromBase64(Base64.getEncoder().encodeToString(new byte[90]), "image/png"))
                .hasMessageContaining("exceeds");
        assertThatThrownBy(() -> fetcher.fromBase64(" \n", "image/png")).hasMessageContaining("empty");
        assertThat(fetcher.fromBase64("AQ\nID", "image/png").bytes()).containsExactly(1, 2, 3);
    }

    @Test
    void nearDuplicatesHaveCloseHashes() {
        DifferenceHashFingerprinter fingerprinter = new DifferenceHashFingerprinter(10_000_000);
        ImageFingerprint big = fingerprinter.fingerprint(new ImageBlob(png(400, 300, true), "image/png"));
        ImageFingerprint small = fingerprinter.fingerprint(new ImageBlob(png(200, 150, true), "image/png"));
        ImageFingerprint other = fingerprinter.fingerprint(new ImageBlob(png(200, 150, false), "image/png"));

        assertThat(big.width()).isEqualTo(400);
        assertThat(big.distanceTo(small)).isLessThanOrEqualTo(6);
        assertThat(big.distanceTo(other)).isGreaterThan(6);
        assertThat(big.sha256()).isNotEqualTo(small.sha256());
    }

    @Test
    void refusesPixelBombsAndHashesUnknownFormats() {
        DifferenceHashFingerprinter tiny = new DifferenceHashFingerprinter(100);

        assertThatThrownBy(() -> tiny.fingerprint(new ImageBlob(png(20, 20, true), "image/png")))
                .hasMessageContaining("limit 100");
        ImageFingerprint unknown = tiny.fingerprint(new ImageBlob(new byte[] {1, 2, 3, 4}, "image/heic"));
        assertThat(unknown.width()).isZero();
        assertThat(unknown.sha256()).hasSize(64);
    }

    @Test
    void refusesUrlsThatAreNotPlainHttp() {
        SafeImageFetcher fetcher = open();

        assertThatThrownBy(() -> fetcher.fetch(URI.create("ftp://cdn.example/a.png")))
                .hasMessageContaining("only http and https");
        assertThatThrownBy(() -> fetcher.fetch(URI.create("cdn.example/a.png")))
                .hasMessageContaining("only http and https");
        assertThatThrownBy(() -> fetcher.fetch(URI.create("http:/a.png"))).hasMessageContaining("no host");
    }

    @Test
    void classifiesServerAnswersAndMediaTypes(WireMockRuntimeInfo wm) {
        SafeImageFetcher fetcher = open();
        stubFor(get(urlEqualTo("/limited")).willReturn(aResponse().withStatus(429)));
        stubFor(get(urlEqualTo("/octet")).willReturn(aResponse()
                .withHeader("Content-Type", "application/octet-stream").withBody(new byte[] {1})));
        stubFor(get(urlEqualTo("/webp")).willReturn(aResponse()
                .withHeader("Content-Type", "Image/WebP; q=1").withBody(new byte[] {1})));
        String base = wm.getHttpBaseUrl();

        assertThatThrownBy(() -> fetcher.fetch(URI.create(base + "/limited")))
                .isInstanceOf(TransientFailureException.class).hasMessageContaining("429");
        assertThat(fetcher.fetch(URI.create(base + "/octet")).mediaType()).isEqualTo("image/jpeg");
        assertThat(fetcher.fetch(URI.create(base + "/webp")).mediaType()).isEqualTo("image/webp");
    }

    @Test
    @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // a fixed public address stands in for DNS
    void unreachableServersAreTransientFailures() {
        SafeImageFetcher closedPort = open();
        SafeImageFetcher publicHost = new SafeImageFetcher(
                new SafeImageFetcher.Settings(1_000, Duration.ofSeconds(2), false),
                host -> List.of(InetAddress.ofLiteral("8.8.8.8")));

        assertThatThrownBy(() -> closedPort.fetch(URI.create("http://127.0.0.1:9/a.png")))
                .isInstanceOf(TransientFailureException.class);
        // passes the address check, then fails to connect: .invalid never resolves
        assertThatThrownBy(() -> publicHost.fetch(URI.create("http://images.invalid/a.png")))
                .isInstanceOf(TransientFailureException.class);
    }

    @Test
    @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // the addresses are what is under test
    void classifiesMoreAddressRanges() {
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("240.0.0.1"))).isTrue();
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("224.0.0.1"))).isTrue();
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("fe80::1"))).isTrue();
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("::"))).isTrue();
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("100.63.0.1"))).isFalse();
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("100.128.0.1"))).isFalse();
        assertThat(SafeImageFetcher.isBlocked(InetAddress.ofLiteral("2001:db8::1"))).isFalse();
    }

    @Test
    void truncatedImagesFallBackToTheContentHash() {
        byte[] png = png(40, 30, true);
        byte[] truncated = java.util.Arrays.copyOf(png, 60);

        ImageFingerprint fingerprint = new DifferenceHashFingerprinter(10_000_000)
                .fingerprint(new ImageBlob(truncated, "image/png"));

        assertThat(fingerprint.width()).isZero();
        assertThat(fingerprint.sha256()).hasSize(64);
    }

    @Test
    void malformedRedirectsAreFetchFailures(WireMockRuntimeInfo wm) {
        stubFor(get(urlEqualTo("/bad-redirect")).willReturn(aResponse().withStatus(302)
                .withHeader("Location", "/image%ZZ.png")));

        assertThatThrownBy(() -> open().fetch(URI.create(wm.getHttpBaseUrl() + "/bad-redirect")))
                .isInstanceOfSatisfying(InvalidInputException.class,
                        e -> assertThat(e.code()).isEqualTo("IMAGE_FETCH_FAILED"));
    }

    @Test
    void bodiesThatStallAfterTheHeadersHitTheDeadline() throws Exception {
        // headers at once, then a few bytes and silence: only the body deadline can end this
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread serving = Thread.ofVirtual().start(() -> {
                try (Socket socket = server.accept()) {
                    if (socket.getInputStream().read(new byte[1024]) < 0) {
                        return;
                    }
                    OutputStream out = socket.getOutputStream();
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: 4096\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    out.write(new byte[16]);
                    out.flush();
                    Thread.sleep(5000);
                } catch (IOException | InterruptedException ignored) {
                    // the client gave up, which is the point
                }
            });
            SafeImageFetcher quick = new SafeImageFetcher(new SafeImageFetcher.Settings(1_000_000,
                    Duration.ofMillis(500), true));

            long start = System.nanoTime();
            assertThatThrownBy(() -> quick.fetch(URI.create("http://127.0.0.1:" + server.getLocalPort() + "/x.png")))
                    .isInstanceOf(TransientFailureException.class).hasMessageContaining("exceeded");
            // well before the server's own 5 s: the watchdog, not the server, ended the read
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
            serving.interrupt();
        }
    }
}
