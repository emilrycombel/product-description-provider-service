package pl.descgen.media;

import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.common.TransientFailureException;
import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.port.out.ImageFetcher;

/**
 * Downloads supplier images without becoming an SSRF proxy: only http(s), every resolved address
 * checked against private, loopback, link-local, CGNAT and metadata ranges, redirects followed by
 * hand and only to the same host, size capped while streaming.
 *
 * <p>Residual risk: the HTTP client resolves the host again when connecting (DNS rebinding). Deploy
 * with an egress policy if suppliers are untrusted.
 */
public final class SafeImageFetcher implements ImageFetcher {

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    static final int MAX_REDIRECTS = 3;

    /** Resolves host names; replaceable in tests. */
    @FunctionalInterface
    public interface HostResolver {
        List<InetAddress> resolve(String host) throws UnknownHostException;
    }

    /**
     * Limits.
     *
     * @param maxBytes             largest accepted image
     * @param timeout              per request
     * @param allowPrivateNetworks allow internal addresses (tests, trusted internal CDNs only)
     */
    public record Settings(long maxBytes, Duration timeout, boolean allowPrivateNetworks) {
    }

    private final Settings settings;
    private final HostResolver resolver;
    private final HttpClient http;

    public SafeImageFetcher(Settings settings) {
        this(settings, host -> List.of(InetAddress.getAllByName(host)));
    }

    public SafeImageFetcher(Settings settings, HostResolver resolver) {
        this.settings = settings;
        this.resolver = resolver;
        this.http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(settings.timeout())
                .build();
    }

    @Override
    public ImageBlob fetch(URI url) {
        URI current = url;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            checkTarget(current);
            HttpResponse<InputStream> response = send(current);
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                current = redirectTarget(current, response);
                continue;
            }
            try (InputStream body = response.body()) {
                if (status == 429 || status >= 500) {
                    throw new TransientFailureException("image server answered HTTP " + status + " for " + current);
                }
                if (status != 200) {
                    throw new InvalidInputException("IMAGE_FETCH_FAILED", "HTTP " + status + " for " + current);
                }
                String mediaType = mediaType(response);
                return new ImageBlob(readWithDeadline(body, current), mediaType);
            } catch (IOException e) {
                throw new TransientFailureException("download of " + current + " failed: " + e.getMessage(), e);
            }
        }
        throw new InvalidInputException("IMAGE_FETCH_FAILED", "too many redirects for " + url);
    }

    @Override
    public ImageBlob fromBase64(String base64, String mediaType) {
        String compact = WHITESPACE.matcher(base64).replaceAll("");
        if (compact.length() / 4L * 3 > settings.maxBytes() + 2L) {
            throw new InvalidInputException("IMAGE_TOO_LARGE",
                    "inline image exceeds " + settings.maxBytes() + " bytes");
        }
        byte[] bytes;
        try {
            // The strict decoder: the MIME decoder silently skips characters outside the alphabet.
            bytes = Base64.getDecoder().decode(compact);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("IMAGE_INVALID", "inline image is not valid base64", e);
        }
        if (bytes.length == 0) {
            throw new InvalidInputException("IMAGE_INVALID", "inline image is empty");
        }
        if (bytes.length > settings.maxBytes()) {
            throw new InvalidInputException("IMAGE_TOO_LARGE",
                    "inline image exceeds " + settings.maxBytes() + " bytes");
        }
        return new ImageBlob(bytes, mediaType);
    }

    private HttpResponse<InputStream> send(URI url) {
        HttpRequest request = HttpRequest.newBuilder(url)
                .timeout(settings.timeout())
                .header("Accept", "image/*")
                .header("User-Agent", "pds-image-fetcher/1")
                .GET()
                .build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IOException e) {
            throw new TransientFailureException("cannot download " + url + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransientFailureException("interrupted while downloading " + url, e);
        }
    }

    private static URI redirectTarget(URI from, HttpResponse<InputStream> response) {
        closeQuietly(response.body());
        String location = response.headers().firstValue("Location")
                .orElseThrow(() -> new InvalidInputException("IMAGE_FETCH_FAILED", "redirect without Location"));
        URI target;
        try {
            target = from.resolve(location);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("IMAGE_FETCH_FAILED", "malformed redirect location: " + location, e);
        }
        if (!from.getHost().equalsIgnoreCase(String.valueOf(target.getHost()))) {
            throw new InvalidInputException("IMAGE_BLOCKED", "redirect to another host refused: " + target);
        }
        return target;
    }

    private void checkTarget(URI url) {
        String scheme = url.getScheme() == null ? "" : url.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new InvalidInputException("IMAGE_BLOCKED", "only http and https image URLs are allowed");
        }
        String host = url.getHost();
        if (host == null || host.isBlank()) {
            throw new InvalidInputException("IMAGE_BLOCKED", "image URL has no host");
        }
        List<InetAddress> addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (UnknownHostException e) {
            throw new InvalidInputException("IMAGE_FETCH_FAILED", "unknown host " + host, e);
        }
        if (!settings.allowPrivateNetworks()) {
            for (InetAddress address : addresses) {
                if (isBlocked(address)) {
                    throw new InvalidInputException("IMAGE_BLOCKED", "image host " + host + " resolves to a "
                            + "non-public address");
                }
            }
        }
    }

    static boolean isBlocked(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = b[0] & 0xFF;
            int second = b[1] & 0xFF;
            return first == 0 || (first == 100 && second >= 64 && second <= 127) || first >= 240;
        }
        return address instanceof Inet6Address && (b[0] & 0xFE) == 0xFC;
    }

    /**
     * The client's timeout ends when the headers arrive, so the body gets its own deadline: a
     * watchdog closes the stream, which makes a stalled read fail instead of blocking forever.
     */
    private byte[] readWithDeadline(InputStream body, URI url) throws IOException {
        AtomicBoolean expired = new AtomicBoolean();
        CompletableFuture<Void> watchdog = CompletableFuture.runAsync(() -> {
            expired.set(true);
            closeQuietly(body);
        }, CompletableFuture.delayedExecutor(settings.timeout().toMillis(), TimeUnit.MILLISECONDS));
        try {
            return readLimited(body);
        } catch (IOException e) {
            if (expired.get()) {
                throw new TransientFailureException("download of " + url + " exceeded " + settings.timeout(), e);
            }
            throw e;
        } finally {
            watchdog.cancel(false);
        }
    }

    private byte[] readLimited(InputStream body) throws IOException {
        byte[] bytes = body.readNBytes((int) Math.min(Integer.MAX_VALUE - 8L, settings.maxBytes() + 1));
        if (bytes.length > settings.maxBytes()) {
            throw new InvalidInputException("IMAGE_TOO_LARGE", "image exceeds " + settings.maxBytes() + " bytes");
        }
        return bytes;
    }

    private static String mediaType(HttpResponse<InputStream> response) {
        Optional<String> header = response.headers().firstValue("Content-Type");
        String type = header.map(h -> h.split(";", 2)[0].strip().toLowerCase(Locale.ROOT)).orElse("");
        if (type.startsWith("image/")) {
            return type;
        }
        if (type.isEmpty() || "application/octet-stream".equals(type) || "binary/octet-stream".equals(type)) {
            return "image/jpeg";
        }
        throw new InvalidInputException("IMAGE_INVALID", "content type " + type + " is not an image");
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) {
            // nothing to recover; the connection is discarded either way
        }
    }
}
