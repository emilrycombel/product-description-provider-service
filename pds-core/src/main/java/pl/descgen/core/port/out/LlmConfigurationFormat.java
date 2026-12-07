package pl.descgen.core.port.out;

import java.io.InputStream;
import java.io.OutputStream;
import pl.descgen.core.llm.LlmConfiguration;

/** The file format the models configuration is exported to and imported from. */
public interface LlmConfigurationFormat {

    /** Writes the configuration to the stream, which stays open. */
    void write(LlmConfiguration configuration, OutputStream out);

    /** Reads a configuration file; a malformed file raises an InvalidInputException. */
    LlmConfiguration read(InputStream in);
}
