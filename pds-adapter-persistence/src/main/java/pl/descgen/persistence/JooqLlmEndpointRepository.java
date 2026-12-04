package pl.descgen.persistence;

import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jspecify.annotations.Nullable;
import pl.descgen.core.llm.ApiKey;
import pl.descgen.core.llm.LlmEndpoint;
import pl.descgen.core.llm.LlmProvider;
import pl.descgen.core.port.out.LlmEndpointRepository;

/** Endpoints; API keys are encrypted with AES-GCM before they reach the database. */
public final class JooqLlmEndpointRepository implements LlmEndpointRepository {

    private final DSLContext dsl;
    private final AesGcmSecretCipher cipher;
    private final PersistenceJson json = new PersistenceJson();

    public JooqLlmEndpointRepository(DSLContext dsl, AesGcmSecretCipher cipher) {
        this.dsl = dsl;
        this.cipher = cipher;
    }

    @Override
    public Optional<LlmEndpoint> find(String name) {
        return dsl.select().from(Db.Endpoint.T).where(Db.Endpoint.NAME.eq(name)).fetchOptional(this::toEndpoint);
    }

    @Override
    public List<LlmEndpoint> list() {
        return dsl.select().from(Db.Endpoint.T).orderBy(Db.Endpoint.NAME).fetch(this::toEndpoint);
    }

    @Override
    public void save(LlmEndpoint e) {
        Map<Field<?>, @Nullable Object> values = values(e);
        dsl.insertInto(Db.Endpoint.T)
                .set(Db.Endpoint.NAME, e.name())
                .set(values)
                .onConflict(Db.Endpoint.NAME).doUpdate()
                .set(values)
                .execute();
    }

    @Override
    public boolean insertIfAbsent(LlmEndpoint e) {
        return dsl.insertInto(Db.Endpoint.T)
                .set(Db.Endpoint.NAME, e.name())
                .set(values(e))
                .onConflict(Db.Endpoint.NAME).doNothing()
                .execute() == 1;
    }

    private Map<Field<?>, @Nullable Object> values(LlmEndpoint e) {
        ApiKey apiKey = e.apiKey();
        byte[] key = apiKey == null ? null : cipher.encrypt(apiKey.value());
        Map<Field<?>, @Nullable Object> values = new LinkedHashMap<>();
        values.put(Db.Endpoint.PROVIDER, e.provider().name());
        values.put(Db.Endpoint.BASE_URL, e.baseUrl().toString());
        values.put(Db.Endpoint.API_KEY_ENC, key);
        values.put(Db.Endpoint.EXTRA_HEADERS, json.write(e.extraHeaders()));
        values.put(Db.Endpoint.TIMEOUT_MS, e.timeout().toMillis());
        values.put(Db.Endpoint.MAX_CONCURRENCY, e.maxConcurrency());
        values.put(Db.Endpoint.VERSION, e.version());
        return values;
    }

    @Override
    public void delete(String name) {
        dsl.deleteFrom(Db.Endpoint.T).where(Db.Endpoint.NAME.eq(name)).execute();
    }

    private LlmEndpoint toEndpoint(Record r) {
        byte[] key = r.get(Db.Endpoint.API_KEY_ENC);
        return new LlmEndpoint(r.get(Db.Endpoint.NAME), LlmProvider.valueOf(r.get(Db.Endpoint.PROVIDER)),
                URI.create(r.get(Db.Endpoint.BASE_URL)), key == null ? null : new ApiKey(cipher.decrypt(key)),
                json.readStringMap(r.get(Db.Endpoint.EXTRA_HEADERS)),
                Duration.ofMillis(r.get(Db.Endpoint.TIMEOUT_MS)), r.get(Db.Endpoint.MAX_CONCURRENCY),
                r.get(Db.Endpoint.VERSION));
    }
}
