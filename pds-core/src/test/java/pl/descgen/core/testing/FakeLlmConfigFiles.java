package pl.descgen.core.testing;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.llm.LlmConfiguration;
import pl.descgen.core.port.out.LlmConfigurationFormat;

/** Keeps the last written configuration and reads back whatever a test puts in {@link #toRead}. */
public final class FakeLlmConfigFiles implements LlmConfigurationFormat {

    public @Nullable LlmConfiguration written;
    public LlmConfiguration toRead = new LlmConfiguration(List.of(), List.of(), Map.of());

    @Override
    public void write(LlmConfiguration configuration, OutputStream out) {
        written = configuration;
    }

    @Override
    public LlmConfiguration read(InputStream in) {
        return toRead;
    }
}
