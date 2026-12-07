package pl.descgen.core.port.out;

import java.util.List;
import java.util.Optional;
import pl.descgen.core.llm.LlmEndpoint;

/** Model servers. API keys are encrypted at rest by the implementation. */
public interface LlmEndpointRepository {

    Optional<LlmEndpoint> find(String name);

    List<LlmEndpoint> list();

    void save(LlmEndpoint endpoint);

    /**
     * Stores the endpoint unless one with its name exists, checking and inserting in one atomic step.
     *
     * @return true when stored, false when an endpoint with that name was already there (left unchanged)
     */
    boolean insertIfAbsent(LlmEndpoint endpoint);

    void delete(String name);
}
