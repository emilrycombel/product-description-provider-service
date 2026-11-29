package pl.descgen.core.port.out;

import java.net.URI;
import pl.descgen.core.extraction.ImageBlob;

/**
 * Downloads supplier images safely. Blocked or invalid targets raise InvalidInputException;
 * network trouble raises TransientFailureException.
 */
public interface ImageFetcher {

    ImageBlob fetch(URI url);

    /** Decodes and checks an inline image against the same limits as downloads. */
    ImageBlob fromBase64(String base64, String mediaType);
}
