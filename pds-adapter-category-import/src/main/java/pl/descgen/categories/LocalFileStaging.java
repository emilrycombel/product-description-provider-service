package pl.descgen.categories;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Pattern;
import pl.descgen.core.common.InvalidInputException;
import pl.descgen.core.port.out.FileStaging;

/**
 * Stages uploads in a private directory under random names. References are validated against a
 * strict pattern, so a reference can never point outside the directory.
 */
public final class LocalFileStaging implements FileStaging {

    private static final Pattern REFERENCE = Pattern.compile("[0-9a-f-]{36}\\.upload");
    private static final int BUFFER = 64 * 1024;

    private final Path directory;

    public LocalFileStaging(Path directory) {
        try {
            this.directory = Files.createDirectories(directory).toRealPath();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot create staging directory " + directory, e);
        }
    }

    @Override
    public String stage(InputStream content, long maxBytes) {
        String reference = UUID.randomUUID() + ".upload";
        Path target = directory.resolve(reference);
        boolean staged = false;
        try {
            try (OutputStream out = Files.newOutputStream(target)) {
                byte[] buffer = new byte[BUFFER];
                long total = 0;
                int read = content.read(buffer);
                while (read >= 0) {
                    total += read;
                    if (total > maxBytes) {
                        throw new InvalidInputException("FILE_TOO_LARGE", "upload exceeds " + maxBytes + " bytes");
                    }
                    out.write(buffer, 0, read);
                    read = content.read(buffer);
                }
            }
            // only after close succeeded: a failed close leaves an incomplete file
            staged = true;
        } catch (IOException e) {
            throw new UncheckedIOException("cannot stage upload", e);
        } finally {
            if (!staged) {
                delete(reference);
            }
        }
        return reference;
    }

    @Override
    public InputStream open(String reference) {
        try {
            return Files.newInputStream(resolve(reference));
        } catch (IOException e) {
            throw new InvalidInputException("FILE_NOT_FOUND", "staged file " + reference + " is gone", e);
        }
    }

    @Override
    public void delete(String reference) {
        try {
            Files.deleteIfExists(resolve(reference));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot delete staged file " + reference, e);
        }
    }

    private Path resolve(String reference) {
        if (!REFERENCE.matcher(reference).matches()) {
            throw new InvalidInputException("FILE_NOT_FOUND", "invalid staged file reference");
        }
        return directory.resolve(reference);
    }
}
