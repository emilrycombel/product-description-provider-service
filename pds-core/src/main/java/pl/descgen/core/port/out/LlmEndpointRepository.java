package pl.descgen.core.port.out;

import java.util.List;
import java.util.Optional;
import pl.descgen.core.llm.LlmEndpoint;

/** Model servers. API keys are encrypted at rest by the implementation. */
public interface LlmEndpointRepository {

    Optional<LlmEndpoint> find(String name);

    List<LlmEndpoint> list();

    void save(LlmEndpoint endpoint);

    void delete(String name);
}
