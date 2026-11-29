package pl.descgen.persistence;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.jooq.DSLContext;
import org.jooq.Record;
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
        ApiKey apiKey = e.apiKey();
        byte[] key = apiKey == null ? null : cipher.encrypt(apiKey.value());
        dsl.insertInto(Db.Endpoint.T)
                .set(Db.Endpoint.NAME, e.name())
                .set(Db.Endpoint.PROVIDER, e.provider().name())
                .set(Db.Endpoint.BASE_URL, e.baseUrl().toString())
                .set(Db.Endpoint.API_KEY_ENC, key)
                .set(Db.Endpoint.EXTRA_HEADERS, json.write(e.extraHeaders()))
                .set(Db.Endpoint.TIMEOUT_MS, e.timeout().toMillis())
                .set(Db.Endpoint.MAX_CONCURRENCY, e.maxConcurrency())
                .set(Db.Endpoint.VERSION, e.version())
                .onConflict(Db.Endpoint.NAME).doUpdate()
                .set(Db.Endpoint.PROVIDER, e.provider().name())
                .set(Db.Endpoint.BASE_URL, e.baseUrl().toString())
                .set(Db.Endpoint.API_KEY_ENC, key)
                .set(Db.Endpoint.EXTRA_HEADERS, json.write(e.extraHeaders()))
                .set(Db.Endpoint.TIMEOUT_MS, e.timeout().toMillis())
                .set(Db.Endpoint.MAX_CONCURRENCY, e.maxConcurrency())
                .set(Db.Endpoint.VERSION, e.version())
                .execute();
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
