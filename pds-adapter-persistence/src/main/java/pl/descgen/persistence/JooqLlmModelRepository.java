package pl.descgen.persistence;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.jooq.DSLContext;
import org.jooq.Record;
import pl.descgen.core.llm.Capability;
import pl.descgen.core.llm.LlmModel;
import pl.descgen.core.llm.ModelParameters;
import pl.descgen.core.port.out.LlmModelRepository;

/** Named models. */
public final class JooqLlmModelRepository implements LlmModelRepository {

    private final DSLContext dsl;
    private final PersistenceJson json = new PersistenceJson();

    public JooqLlmModelRepository(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public Optional<LlmModel> find(String name) {
        return dsl.select().from(Db.Model.T).where(Db.Model.NAME.eq(name)).fetchOptional(this::toModel);
    }

    @Override
    public List<LlmModel> list() {
        return dsl.select().from(Db.Model.T).orderBy(Db.Model.NAME).fetch(this::toModel);
    }

    @Override
    public List<LlmModel> listByEndpoint(String endpointName) {
        return dsl.select().from(Db.Model.T).where(Db.Model.ENDPOINT_NAME.eq(endpointName)).orderBy(Db.Model.NAME)
                .fetch(this::toModel);
    }

    @Override
    public void save(LlmModel m) {
        String[] capabilities = m.capabilities().stream().map(Enum::name).sorted().toArray(String[]::new);
        dsl.insertInto(Db.Model.T)
                .set(Db.Model.NAME, m.name())
                .set(Db.Model.ENDPOINT_NAME, m.endpointName())
                .set(Db.Model.REMOTE_MODEL_ID, m.remoteModelId())
                .set(Db.Model.PARAMS, json.write(m.parameters()))
                .set(Db.Model.CAPABILITIES, capabilities)
                .set(Db.Model.VERSION, m.version())
                .onConflict(Db.Model.NAME).doUpdate()
                .set(Db.Model.ENDPOINT_NAME, m.endpointName())
                .set(Db.Model.REMOTE_MODEL_ID, m.remoteModelId())
                .set(Db.Model.PARAMS, json.write(m.parameters()))
                .set(Db.Model.CAPABILITIES, capabilities)
                .set(Db.Model.VERSION, m.version())
                .execute();
    }

    @Override
    public void delete(String name) {
        dsl.deleteFrom(Db.Model.T).where(Db.Model.NAME.eq(name)).execute();
    }

    private LlmModel toModel(Record r) {
        Set<Capability> capabilities = Arrays.stream(r.get(Db.Model.CAPABILITIES))
                .map(Capability::valueOf)
                .collect(Collectors.toSet());
        return new LlmModel(r.get(Db.Model.NAME), r.get(Db.Model.ENDPOINT_NAME), r.get(Db.Model.REMOTE_MODEL_ID),
                json.read(r.get(Db.Model.PARAMS), ModelParameters.class), capabilities, r.get(Db.Model.VERSION));
    }
}
