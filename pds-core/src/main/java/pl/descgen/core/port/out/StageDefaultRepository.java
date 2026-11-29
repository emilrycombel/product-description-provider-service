package pl.descgen.core.port.out;

import java.util.Map;
import java.util.Optional;
import pl.descgen.core.llm.LlmStage;

/** Default model name per stage. */
public interface StageDefaultRepository {

    Optional<String> find(LlmStage stage);

    Map<LlmStage, String> findAll();

    void set(LlmStage stage, String modelName);

    void clear(LlmStage stage);
}
