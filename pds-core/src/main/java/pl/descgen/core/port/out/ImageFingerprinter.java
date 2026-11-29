package pl.descgen.core.port.out;

import pl.descgen.core.extraction.ImageBlob;
import pl.descgen.core.extraction.ImageFingerprint;

/** Content and perceptual hashes of an image. */
public interface ImageFingerprinter {

    ImageFingerprint fingerprint(ImageBlob image);
}
