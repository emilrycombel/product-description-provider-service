package pl.descgen.core.port.out;

import java.io.InputStream;

/** Holds uploaded files until a job processes them. */
public interface FileStaging {

    /** Stores the stream (rejecting more than {@code maxBytes}) and returns an opaque reference. */
    String stage(InputStream content, long maxBytes);

    InputStream open(String reference);

    void delete(String reference);
}
