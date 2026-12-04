package pl.descgen.core.port.out;

import java.util.Map;
import java.util.Optional;
import pl.descgen.core.llm.LlmStage;

/** Default model name per stage. */
public interface StageDefaultRepository {

    Optional<String> find(LlmStage stage);

    Map<LlmStage, String> findAll();

    void set(LlmStage stage, String modelName);

    /**
     * Sets the default unless the stage has one, checking and setting in one atomic step.
     *
     * @return true when set, false when the stage already had a default (left unchanged)
     */
    boolean setIfAbsent(LlmStage stage, String modelName);

    void clear(LlmStage stage);
}
