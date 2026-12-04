package pl.descgen.core.port.out;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import pl.descgen.core.prompt.PromptBundle;

/** The file format prompts are exported to and imported from. */
public interface PromptFileFormat {

    /** Writes the prompts to the stream, which stays open. */
    void write(List<PromptBundle> prompts, OutputStream out);

    /** Reads every prompt in the file; a malformed file raises an InvalidInputException. */
    List<PromptBundle> read(InputStream in);
}
