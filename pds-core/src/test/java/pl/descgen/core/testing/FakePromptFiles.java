package pl.descgen.core.testing;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import pl.descgen.core.port.out.PromptFileFormat;
import pl.descgen.core.prompt.PromptBundle;

/** Keeps the last written prompts and reads back whatever a test puts in {@link #toRead}. */
public final class FakePromptFiles implements PromptFileFormat {

    public final List<PromptBundle> written = new ArrayList<>();
    public final List<PromptBundle> toRead = new ArrayList<>();

    @Override
    public void write(List<PromptBundle> prompts, OutputStream out) {
        written.clear();
        written.addAll(prompts);
    }

    @Override
    public List<PromptBundle> read(InputStream in) {
        return List.copyOf(toRead);
    }
}
