package pl.descgen.core.port.out;

import java.util.List;
import java.util.Optional;
import pl.descgen.core.llm.LlmModel;

/** Named models. */
public interface LlmModelRepository {

    Optional<LlmModel> find(String name);

    List<LlmModel> list();

    List<LlmModel> listByEndpoint(String endpointName);

    void save(LlmModel model);

    /**
     * Stores the model unless one with its name exists, checking and inserting in one atomic step.
     *
     * @return true when stored, false when a model with that name was already there (left unchanged)
     */
    boolean insertIfAbsent(LlmModel model);

    void delete(String name);
}
