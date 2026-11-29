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

    void delete(String name);
}
