# Product Description Provider Service

An internal service that turns messy, multi-supplier and multi-language product
data (titles, descriptions, images) into structured product facts, assigns an
Allegro category and generates Polish product descriptions: Allegro-compatible
JSON plus simple HTML with emoji.

> **No authentication by design.** The service is meant for an internal network.
> It binds to `127.0.0.1` by default. Set `PDS_BIND_ADDRESS` only to an interface
> that is not reachable from outside.

## What it does

| Area | Summary |
|---|---|
| Structured data | `PUT /api/v1/products/{externalId}/structured-data` takes supplier sources (text plus image URLs or inline images). An async job identifies the product, extracts facts per source and per image, drops facts about unrelated objects (a phone shown under a screen protector), dedupes images (sha256 + dHash) and merges facts deterministically. Text wins over images, supplier priority breaks ties and unresolved conflicts become warnings. |
| Category | Assigned automatically from a trigram shortlist and a model choice, or set by `PUT …/category`. Low confidence leaves the product as `needsReview`. |
| Description | `PUT …/description` generates a description in `pl-PL` from the current structured data. The output is validated (HTML whitelist, title 12–75 characters, 40,000-byte limit, image ids, GPSR) and gets one repair turn. It is then proof-read for Polish without touching protected tokens (EAN, SKU, model codes). |
| Renderings | `GET …/description` returns HAL JSON. Use `?format=allegro` for exact Allegro JSON (needs gallery URLs; set them with `PUT …/images/{id}/gallery-url`) or `?format=html` for HTML with a `lang` attribute. The `describedby` link points to the structured-data version used, and `stale` shows whether the data has changed since. |
| Collection templates | Sibling products (same category, same non-variant facts) reuse the description with only the variant details replaced. Inflected values (colour, material) are polished again. Variant keys have defaults and can be edited per category. |
| Prompts | Versioned prompts per stage. A category prompt replaces the default and is inherited by subcategories (nearest ancestor wins). Output contracts are appended in code, so a prompt edit cannot break parsing. |
| LLMs | Named endpoints (OpenAI, LiteLLM, LM Studio, llama.cpp or any OpenAI-compatible server), each with any number of models. Each stage (extraction, vision, category, description, polish) has a default model, and each request can override it. API keys are encrypted at rest (AES-GCM) and never returned. Every endpoint has a concurrency limit. |
| Jobs | Every heavy call is asynchronous: `202 Accepted` with a job link, a PostgreSQL queue using `FOR UPDATE SKIP LOCKED`, idempotent resubmission, retries with backoff and virtual-thread workers. |
| Admin UI | `/admin`: LLM endpoints, models and defaults, prompts, category import and prompt assignment, product lookup and jobs. |

## Architecture

Hexagonal. `pds-core` has no framework dependencies; ArchUnit enforces this in `pds-bootstrap`.

```
pds-core                     domain, use cases, ports (no Spring, no jOOQ, no LangChain4j)
pds-adapter-persistence      PostgreSQL + jOOQ + Flyway
pds-adapter-llm              LangChain4j (OpenAI-compatible chat, JSON-schema structured output)
pds-adapter-media            SSRF-safe image fetcher, dHash fingerprinting
pds-adapter-category-import  Allegro category dump reader (JSON array, wrapper object or NDJSON)
pds-adapter-rest             REST API (HAL links, RFC 9457 problem details)
pds-adapter-ui               Thymeleaf admin UI
pds-bootstrap                Spring Boot application, wiring, job workers
pds-e2e-tests                Testcontainers PostgreSQL + WireMock model server, full flow
```

## Requirements

- JDK 25, Maven 3.9+
- PostgreSQL 19 with the `pg_trgm` extension (the Flyway baseline creates it)
- Docker, only for integration and end-to-end tests (Testcontainers)

## Build

```bash
mvn verify                 # unit + integration + e2e tests, all quality gates
mvn verify -Pfast          # unit tests only: skips Checkstyle, PMD, CPD, SpotBugs, JaCoCo and the ITs
                           # (Error Prone and NullAway still run, they are part of compilation)
mvn -pl pds-core test      # the domain alone, no Docker needed
mvn sonar:sonar -Dsonar.host.url=… -Dsonar.token=…
```

Quality gates that run in `verify`:

- Error Prone + NullAway (JSpecify mode, `-Werror`)
- Checkstyle
- PMD + CPD
- SpotBugs + FindSecBugs
- JaCoCo: 90% line and branch coverage in core and adapters, merged across unit and integration tests

## Run

```bash
docker run -d --name pds-db -e POSTGRES_USER=pds -e POSTGRES_PASSWORD=pds -e POSTGRES_DB=pds \
  -p 127.0.0.1:5432:5432 postgres:19

export PDS_ENCRYPTION_KEY="$(openssl rand -base64 32)"   # keep it; stored API keys depend on it
java -jar pds-bootstrap/target/pds-bootstrap-*-exec.jar
```

| Variable | Default | Purpose |
|---|---|---|
| `PDS_DB_URL` | `jdbc:postgresql://localhost:5432/pds` | JDBC URL |
| `PDS_DB_USER` / `PDS_DB_PASSWORD` | `pds` / `pds` | Database credentials |
| `PDS_ENCRYPTION_KEY` | none | Base64 32-byte key used to encrypt LLM API keys. Required to start the service. |
| `PDS_BIND_ADDRESS` | `127.0.0.1` | Interface to listen on |
| `PDS_PORT` | `8080` | HTTP port |
| `PDS_WORKER_THREADS` | `4` | Job workers |
| `PDS_STAGING_DIR` | tmp dir | Upload staging for category dumps |

Never commit a real encryption key or API key.

## First steps

```bash
# 1. An endpoint, two models on that one LM Studio server, and the stage defaults
curl -X PUT localhost:8080/api/v1/llm-endpoints/lmstudio -H 'Content-Type: application/json' \
  -d '{"provider":"LM_STUDIO","baseUrl":"http://10.0.0.5:1234/v1","maxConcurrency":1}'
curl -X PUT localhost:8080/api/v1/llm-models/qwen-vl -H 'Content-Type: application/json' \
  -d '{"endpoint":"lmstudio","remoteModelId":"qwen2.5-vl-7b","capabilities":["VISION","JSON_SCHEMA"]}'
curl -X PUT localhost:8080/api/v1/llm-models/bielik -H 'Content-Type: application/json' \
  -d '{"endpoint":"lmstudio","remoteModelId":"bielik-11b-v2.3-instruct","capabilities":["JSON_SCHEMA"]}'
# VISION and CATEGORY fall back to EXTRACTION; DESCRIPTION and POLISH need their own defaults
curl -X PUT localhost:8080/api/v1/llm-defaults/EXTRACTION -H 'Content-Type: application/json' -d '{"model":"qwen-vl"}'
curl -X PUT localhost:8080/api/v1/llm-defaults/DESCRIPTION -H 'Content-Type: application/json' -d '{"model":"qwen-vl"}'
curl -X PUT localhost:8080/api/v1/llm-defaults/POLISH -H 'Content-Type: application/json' -d '{"model":"bielik"}'

# 2. Import the Allegro category dump
curl -F file=@categories.json localhost:8080/api/v1/categories:import

# 3. Submit a product, follow the job link, then generate the description
curl -X PUT localhost:8080/api/v1/products/SKU-1/structured-data -H 'Content-Type: application/json' -d @sources.json
curl -X PUT localhost:8080/api/v1/products/SKU-1/description -H 'Content-Type: application/json' -d '{}'
curl 'localhost:8080/api/v1/products/SKU-1/description?format=html'
```

The full set of routes is in `ProductController` and `AdminController` (`pds-adapter-rest`).

## Status: first build checklist

The code was written without access to Maven Central or Docker. The domain module
(`pds-core`) and the media adapter were compiled with `javac -Werror` and exercised
by smoke runs. Everything else has not been compiled yet. Expect small fixes on the
first `mvn verify`:

- [ ] Dependency versions in the root `pom.xml` (Spring Boot 4.1.1, LangChain4j 1.22.0, jOOQ 3.21.9, plugin versions)
- [ ] Spring Boot 4 starter names (`spring-boot-starter-webmvc`, …) and `HttpStatus.UNPROCESSABLE_CONTENT`
- [ ] Jackson 3 method names (`tools.jackson.*`: `asString`, `isString`, …)
- [ ] LangChain4j builder and response-format API (`OpenAiChatModel`, `JsonSchema`, `ImageContent`)
- [ ] Testcontainers 2 artifacts and package (`org.testcontainers.postgresql.PostgreSQLContainer`)
- [ ] Error Prone `--add-exports` in `.mvn/jvm.config` for JDK 25
- [ ] Coverage thresholds once the real numbers are known
