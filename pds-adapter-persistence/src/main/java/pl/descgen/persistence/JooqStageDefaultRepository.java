package pl.descgen.persistence;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.jooq.DSLContext;
import pl.descgen.core.llm.LlmStage;
import pl.descgen.core.port.out.StageDefaultRepository;

/** Default model per stage. */
public final class JooqStageDefaultRepository implements StageDefaultRepository {

    private final DSLContext dsl;

    public JooqStageDefaultRepository(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public Optional<String> find(LlmStage stage) {
        return dsl.select(Db.StageDefault.MODEL_NAME).from(Db.StageDefault.T)
                .where(Db.StageDefault.STAGE.eq(stage.name()))
                .fetchOptional(Db.StageDefault.MODEL_NAME);
    }

    @Override
    public Map<LlmStage, String> findAll() {
        Map<LlmStage, String> out = new EnumMap<>(LlmStage.class);
        dsl.select(Db.StageDefault.STAGE, Db.StageDefault.MODEL_NAME).from(Db.StageDefault.T)
                .fetch().forEach(r -> out.put(LlmStage.valueOf(r.value1()), r.value2()));
        return out;
    }

    @Override
    public void set(LlmStage stage, String modelName) {
        dsl.insertInto(Db.StageDefault.T)
                .set(Db.StageDefault.STAGE, stage.name())
                .set(Db.StageDefault.MODEL_NAME, modelName)
                .onConflict(Db.StageDefault.STAGE).doUpdate().set(Db.StageDefault.MODEL_NAME, modelName)
                .execute();
    }

    @Override
    public boolean setIfAbsent(LlmStage stage, String modelName) {
        return dsl.insertInto(Db.StageDefault.T)
                .set(Db.StageDefault.STAGE, stage.name())
                .set(Db.StageDefault.MODEL_NAME, modelName)
                .onConflict(Db.StageDefault.STAGE).doNothing()
                .execute() == 1;
    }

    @Override
    public void clear(LlmStage stage) {
        dsl.deleteFrom(Db.StageDefault.T).where(Db.StageDefault.STAGE.eq(stage.name())).execute();
    }
}
