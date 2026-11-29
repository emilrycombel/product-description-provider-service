package pl.descgen.bootstrap;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code pds.*} configuration.
 *
 * @param encryptionKey base64 AES-256 key for API keys at rest
 * @param stagingDir    directory for uploaded dumps
 * @param worker        job worker settings
 * @param images        image download and dedupe settings
 * @param llm           model call settings
 * @param suppliers     supplier settings
 */
@ConfigurationProperties("pds")
public record PdsProperties(String encryptionKey, Path stagingDir, Worker worker, Images images, Llm llm,
        Suppliers suppliers) {

    /**
     * Job workers.
     *
     * @param threads      virtual worker threads
     * @param pollInterval idle wait between polls
     * @param maxAttempts  attempts before a transient failure becomes final
     * @param baseBackoff  first retry delay, doubled per attempt
     * @param staleAfter   RUNNING jobs older than this are requeued
     */
    public record Worker(int threads, Duration pollInterval, int maxAttempts, Duration baseBackoff,
            Duration staleAfter) {
    }

    /**
     * Images.
     *
     * @param maxBytes             largest image
     * @param maxPixels            largest decoded image
     * @param timeout              download timeout
     * @param allowPrivateNetworks allow internal hosts
     * @param dedupeDistance       perceptual-hash distance treated as the same image
     */
    public record Images(long maxBytes, long maxPixels, Duration timeout, boolean allowPrivateNetworks,
            int dedupeDistance) {
    }

    /**
     * Model calls.
     *
     * @param permitWait            how long a call may wait for a free slot on its endpoint
     * @param allowApiKeysOverHttp  accept API keys for plain-http endpoints on other hosts
     */
    public record Llm(Duration permitWait, boolean allowApiKeysOverHttp) {
    }

    /**
     * Suppliers.
     *
     * @param priorities conflict priority per supplier id
     */
    public record Suppliers(Map<String, Integer> priorities) {
    }
}
