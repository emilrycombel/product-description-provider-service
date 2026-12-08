# Product Description Provider Service

An internal service that turns messy, multi-supplier and multi-language product data (titles,
descriptions, images) into **structured product facts**, assigns an **Allegro category** and
generates **Polish product descriptions**: Allegro-compatible JSON plus simple HTML with emoji.

> [!IMPORTANT]
> **There is no authentication, by design.** This is an internal service. It binds to `127.0.0.1` by
> default. Set `PDS_BIND_ADDRESS` only to an interface that cannot be reached from outside your
> trusted network.

## Contents

- [Features](#features)
- [Quick start](#quick-start)
- [API documentation (OpenAPI / Swagger UI)](#api-documentation-openapi--swagger-ui)
- [Concepts](#concepts)
- [Walkthrough: from supplier data to an Allegro description](#walkthrough-from-supplier-data-to-an-allegro-description)
- [API reference](#api-reference)
- [Errors](#errors)
- [Configuration](#configuration)
- [Setting up LLM servers](#setting-up-llm-servers)
- [Admin UI](#admin-ui)
- [Operations](#operations)
- [Security](#security)
- [Architecture](#architecture)
- [Development](#development)
- [Troubleshooting](#troubleshooting)

## Features

- **Structured data from any supplier and language.** Send titles, descriptions and images from
  several suppliers. An asynchronous job identifies the product and extracts facts per text and
  per image. Every fact keeps where it came from.
- **Images that tell the truth.** Images are deduplicated across suppliers with sha256 and a
  perceptual hash. Each image is classified, and facts about objects that are only *shown* are
  ignored: a screen protector photographed on a phone does not make the product a phone.
- **Deterministic merging.** Values are normalised and compared. Text beats images, supplier
  priority breaks ties, and anything left unresolved becomes a conflict you can see and correct.
- **Allegro categories.** Assigned automatically from a trigram shortlist and a model choice that
  learns from earlier decisions, or set explicitly.
- **Descriptions for Allegro.** Polish sections with simple HTML and emoji, validated against
  Allegro's rules, with one automatic repair turn. A proof-reading pass follows, and it cannot
  change numbers, units, EANs or SKUs.
- **Three renderings.** HAL JSON with links to the exact data version used, the exact Allegro
  description JSON, and an HTML preview with a `lang` attribute.
- **Collection templates.** Sibling products, such as the same case for different phones or in
  other colours, reuse a description and only the product details are replaced.
- **Prompts per category.** System prompts are versioned per stage. A category prompt applies to
  all its subcategories.
- **Any OpenAI-compatible LLM.** OpenAI, LiteLLM, LM Studio and llama.cpp are supported, with many
  models per server. Each stage has a default model, and every request can override it.
- **Built for unattended work.** A PostgreSQL job queue gives idempotent submission, retries with
  backoff and virtual-thread workers. Several instances can run against one database.
- **Offer audit.** Send an existing Allegro offer (title, description, images) to get it scored
  and then optimization hints, each version kept with its analysis and the models that made it.
- **OpenAPI 3.1 and Swagger UI**, plus an admin UI for configuration.

## Quick start

**Requirements:**

- JDK 25 and Maven 3.9+.
- PostgreSQL 19. The `pg_trgm` extension is created by the Flyway baseline.
- An OpenAI-compatible LLM server: LM Studio, llama.cpp, LiteLLM or OpenAI.
- Docker, needed only to run the integration and end-to-end tests.

```bash
# 1. Database
docker run -d --name pds-db -e POSTGRES_USER=pds -e POSTGRES_PASSWORD=pds -e POSTGRES_DB=pds \
  -p 127.0.0.1:5432:5432 postgres:19

# 2. Build (add -Pfast to skip the analysers and integration tests)
mvn -B verify

# 3. Run. Keep the key: stored LLM API keys can only be decrypted with it.
export PDS_ENCRYPTION_KEY="$(openssl rand -base64 32)"
java -jar pds-bootstrap/target/pds-bootstrap-*-exec.jar
```

Then open:

| URL | What |
|---|---|
| http://localhost:8080/swagger-ui.html | Interactive API documentation |
| http://localhost:8080/v3/api-docs | OpenAPI 3.1 document (JSON; `.yaml` for YAML) |
| http://localhost:8080/admin | Admin UI |
| http://localhost:8080/actuator/health | Health check |

Before the first product, [configure an LLM server](#setting-up-llm-servers) and
[import the Allegro category tree](#3-import-the-allegro-category-tree).

## API documentation (OpenAPI / Swagger UI)

The service publishes its API as an **OpenAPI 3.1** document generated from the code
([springdoc-openapi](https://springdoc.org)):

- `GET /v3/api-docs` returns the document as JSON, and `GET /v3/api-docs.yaml` returns it as YAML.
- `GET /swagger-ui.html` opens Swagger UI, where you can try every request.

The document covers only the JSON API (`/api/**`), not the admin UI pages. Every operation has:

- a summary and a description;
- request and response examples for the main flows;
- the shared [problem-details](#errors) error responses.

The asynchronous operations document their `202 Accepted` response and its `Location` header.
An end-to-end test fails the build if any `/api` endpoint is missing from the document or lacks a
summary.

To generate a client, point any OpenAPI generator at a running instance:

```bash
curl -s localhost:8080/v3/api-docs.yaml > pds-openapi.yaml
openapi-generator-cli generate -i pds-openapi.yaml -g typescript-fetch -o clients/ts
```

To switch the document and Swagger UI off, for example on an instance other teams can reach, set
`PDS_OPENAPI_ENABLED=false`.

## Concepts

### Products and external ids

A product is identified by **your** id, the `externalId` in every product URL. It may contain
letters, digits and `._:-`, up to 128 characters, and may not consist only of dots. The service
never invents product ids.

### Structured data

Structured data is the service's understanding of a product. It is stored as **immutable
versions**: every extraction, correction or category change writes version *n + 1*.

| Field | Meaning |
|---|---|
| `facts` | `key`, `values`, `unit`, `confidence` and `provenance`: which supplier, which field (`TITLE`, `DESCRIPTION`, `IMAGE`) and which image |
| `conflicts` | Values the merger could not decide between. Correct them with a [fact patch](#correct-facts) |
| `images` | Unique images: `id` (`img-1`, `img-2`, …), size, role, what they depict, the source URLs merged into them and the Allegro gallery URL, if set |
| `categoryId` / `needsCategory` | The assigned Allegro leaf category, or `needsCategory: true` when none could be chosen with confidence |
| `warnings` | Everything the service decided not to use, with a reason |
| `models` | Which model served each stage |
| `contentHash` | Hash of category and facts. Descriptions compare it to detect stale data |

**Merging rules:**

- Values are normalised for comparison: case, whitespace, decimal commas, and `1.0 mm` = `1 mm`.
  Identifier facts such as `model`, `sku` and `ean` are compared as written.
- A value read from text beats the same key read from an image.
- Between suppliers, the higher [supplier priority](#configuration) wins. Agreement between
  suppliers raises the confidence.
- List facts such as `compatibleModels` are combined. A value that only one supplier gave is
  flagged in `warnings`.
- An unresolved disagreement keeps the most confident value and records a conflict.

**Image roles:**

- `PRODUCT_ONLY`: the product alone.
- `PRODUCT_IN_USE`: the product on or with another object. Only facts about the product are used.
- `PACKAGING`: the box or label. Good for EAN and contents.
- `CONTEXT_ONLY`: something else. No facts are taken.

Images that are too small or not allowed in a description are kept for reference, but the model
cannot place them.

### Categories

Categories come from an Allegro category dump that you import, so the service needs no Allegro
API access. Only leaf categories are assignable. You can also add, rename, retire and restore
categories in the admin UI or the API, for example to add levels your dump lacks. Those edits
last until the next import, which makes the tree match the dump again; download the tree
(`GET /categories:export`) and import that file instead to keep them. When extraction is not given a category:

1. The extraction model gives 2–5 Polish keyword phrases a buyer would use ("szkło hartowane",
   "etui na telefon"). Allegro category names are Polish, so supplier titles in other languages
   only add context.
2. Every active leaf category is ranked by the keyword words found in its path, across Polish
   word forms (kabel / kable, szkło / szkła). Words the keywords repeat weigh more, and context
   words such as "telefon" choose between same-named leaves ("Folie i szkła ochronne" exists for
   phones, tablets and smartwatches). The best 25 form the shortlist.
   Accessories for consoles and similar devices are filed under the device ("Sony PlayStation 5
   (PS5) > Akcesoria"), so up to 10 categories matching the compatible models plus "akcesoria"
   are added after them.
3. An earlier decision for a similar product (same brand, series and type) goes to the top.
4. A model picks one from the shortlist with a confidence. Below 0.5 the product stays
   `needsCategory`, and the reason is in the structured data's warnings.

You can always set the category explicitly. Explicit choices are remembered for similar products.

### Descriptions

A description is generated from one structured-data version, by default the latest. It contains:

- a **title** of 12–75 characters with at least three words and no emoji;
- **1–100 sections**, each with one or two items (a text, or an image by id). Text uses only
  `h1`, `h2`, `p`, `ul`, `ol`, `li` and `b`, and the whole description must fit Allegro's
  40,000-byte limit;
- a **GPSR block** (manufacturer, EU responsible person, safety information), marked
  `REQUIRES_REVIEW` until a person verifies it.

**Pipeline:**

1. The model writes the description from the facts, using the category's prompt. Without a
   category the default prompt is used, no collection template is made or reused, and the
   description carries a warning; Allegro still needs the category when you create the offer.
2. A validator checks the HTML policy, title rules, size, image ids, and every EAN or SKU against
   the facts.
3. If anything fails, the model gets one repair turn with the exact violations.
4. An optional proof-reading pass (`POLISH`) improves the Polish. Any edit that changes a number,
   unit, EAN, SKU or model code is rejected and the original text is kept.

Each description has a `describedby` link to the structured-data version it was written from.
`stale: true` means newer structured data differs. Regenerate when you want; nothing regenerates
automatically.

**Renderings** of the same description (`?format=`):

- `hal` (default): the HAL resource with sections, metadata, validation warnings, generation info
  and links.
- `allegro`: the exact JSON for Allegro's `description` field. Image items need gallery URLs; set
  them with `PUT …/images/{imageId}/gallery-url`. Without them the response is `409`.
- `html`: an HTML page with `lang="pl-PL"`, for previews. Images use gallery URLs if set,
  otherwise source URLs.

### Collection templates

Products of one collection (same category, same facts apart from **variant keys**, same prompt
version and language) can share a description. The first description written becomes a template:
variant values such as colour, compatible models, EAN, SKU, dimensions, weight and pieces in the
package are replaced by placeholders. Siblings then get the template with their own values.

- **Colour** keeps its Polish grammar. When the colour is a regular adjective (czarny, biały,
  niebieski), each form in the text gets a placeholder for that form: "w kolorze czarnym" becomes
  `w kolorze {{color:ym}}` and renders "w kolorze białym" for a white sibling; `{{color:^e}}` is
  "Czarne" with a capital. A sibling whose colour is no such adjective (khaki, Midnight) gets its
  own description instead. Colours that are not adjectives stay plain `{{color}}` placeholders,
  and those sections, like material, are proof-read again in context.
- **Pieces in package** is found where a unit follows the number: "2 szt.", "3 sztuki", "2-pak".

The templatizer **refuses** to make a template when a replacement would be unsafe. That covers a
value that:

- also appears inside another word or with different capitalisation;
- is split by markup;
- is a list member mentioned outside the full list;
- is a colour form it cannot fill for another colour ("czarno-biały", "CZARNY");
- is the pieces count written without a unit ("zestaw 2 szkieł"). Decimals ("2.5D") and
  multipliers in package contents ("1 x Zestaw") are not counts.

In those cases the product simply gets its own description.

- `templateMode` controls the behaviour per request: `AUTO` (default), `FORCE_NEW` or `NONE`.
- Variant keys can be changed per category, and the defaults apply otherwise.
- A retired template is no longer reused.

### Prompts

Every stage has a default system prompt. The shipped prompts live in
`pds-bootstrap/src/main/resources/prompts/` and are seeded at the first start. Prompts are
versioned. A description records the prompt version it was written with, and existing
descriptions are not changed by a new version.

For descriptions, a prompt can be **assigned to a category**. Subcategories inherit it, the
nearest assigned ancestor wins, and the default applies otherwise. The output format (JSON schema)
is appended by the service, so editing a prompt cannot break parsing.

Prompts travel as one JSON file (`GET /prompts:export`, `POST /prompts:import`, or the buttons on
the Prompts page): every prompt with all its versions, defaults and category assignments. An
import only adds: missing prompts, versions whose text a prompt does not have (the file's current
text becomes the newest version), defaults for stages that have none and prompts for categories
that have none. It never deletes or replaces: a file that would make another prompt a stage's
default, move a category to another prompt, or that has another problem (two defaults for one
stage, a prompt whose stage differs here) is refused before anything changes.

### LLM endpoints, models and stages

- An **endpoint** is a named OpenAI-compatible server: base URL, optional API key, extra headers,
  timeout and `maxConcurrency`. API keys are write-only and encrypted with AES-GCM.
- A **model** is a named model on an endpoint: its remote id, temperature, token limit, retries
  and **capabilities** (`VISION`, `JSON_SCHEMA`, `JSON_MODE`). One endpoint, such as one LM Studio
  or LiteLLM server, can serve any number of models.
- A **stage** is a step that needs a model:

  | Stage | Used for | Needs | Falls back to |
  |---|---|---|---|
  | `EXTRACTION` | Product identity and text facts | – | – |
  | `VISION` | Reading images | `VISION` | `EXTRACTION` |
  | `CATEGORY` | Choosing a category | – | `EXTRACTION` |
  | `DESCRIPTION` | Writing descriptions | – | – |
  | `POLISH` | Proof-reading Polish | – | – |
  | `OFFER_AUDIT` | Scoring an existing offer | – (sees images only with `VISION`) | `DESCRIPTION` |
  | `OFFER_OPTIMIZATION` | Improvement hints for an audited offer | – (as above) | `DESCRIPTION` |

  Each stage has a default model. Every request can override it through `models`, for example
  `{"VISION": "qwen-vl"}`, or the `?model=` shorthand when generating a description.

The models configuration travels as one JSON file (`GET /llm-config:export`,
`POST /llm-config:import`, or the download link and import form on the Models page): every
endpoint, model and stage default. Exports never carry secrets: an endpoint says only whether it
has an API key (`hasApiKey`) and which headers it sends (`extraHeaderNames`). To bring secrets
along, add them to the file by hand: `"apiKey": "sk-…"` and `"extraHeaders": {"OpenAI-Project": "…"}`
on the endpoint. An `OPENAI` endpoint needs its key in the file. Keys and headers left out are
listed under `secretsToEnter`, and you enter them by saving the endpoint again.

An import only adds: endpoints and models whose names are not here yet, and defaults for stages
without one. What is already here is kept as it is and listed under `kept`, including a row someone
else saves while the import runs: each row is inserted only if it is still absent, in one atomic
step. Every entry of the file is checked, kept ones included, and a model on an unknown endpoint, a
default naming an unknown model or one without the stage's capabilities, a missing required key or
an unsupported `formatVersion` refuses the whole file before anything changes.

### Offer audit

Existing Allegro offers can be checked and improved without being products of this service.
`PUT /api/v1/offers/{offerId}` takes the offer as Allegro shows it: `title` (or `name`), the
`description` object (`{"sections": [...]}`) and `images` in gallery order, each a `url` the
service fetches or inline `base64` with a `mediaType` (JPEG, PNG, WebP or GIF). Optional parts:
`category` (an id, a path or `{"id": ...}`), `parameters`, `keywordEvidence`, `performance`, `gpsr`
(any JSON), and `productId`, a product of this service whose latest structured data are sent as
the verified facts.

Each ingestion becomes a **version**, and two jobs run on it:

1. **Audit** (`OFFER_AUDIT`): scores the title, description, each image and the gallery, lists
   issues and improvement briefs.
2. **Optimization** (`OFFER_OPTIMIZATION`): starts when the audit is stored and proposes up to three
   titles, an Allegro description, image actions and manual checks, from the offer and its audit.

The models see the pixels only when they have `VISION`; otherwise each image is described as not
sent and the auditor scores the listing as text only. An image that cannot be fetched is described
the same way instead of failing the step, also when its server is down or too slow. The service also checks the answers: whether the scores
follow the prompt's formula and thresholds, and whether a proposed title or description breaks
Allegro's rules (length, sections, HTML tags, 40,000 bytes, image URLs from the gallery). These
findings are stored as `checks` next to the answer; they never discard it.

**Nothing changed, nothing runs.** The content (title, description, images, the optional parts and
the linked product's data version) is hashed. If it equals the latest version's and that analysis
has not failed, the answer is `200` with `unchanged: true` and nothing starts. Send `force: true`
(or `?force=true`), or `POST /offers/{offerId}:reanalyse`, to analyse it again as a new version,
for example after choosing other models (`models`) or editing a prompt. A re-analysis copies the
stored content as it is, including the linked product's data version; a forced resend uses the
product's latest data. While an analysis of the
offer is running, a new one is refused with `409 OFFER_ANALYSIS_RUNNING`.

Each version keeps its content, both answers in full, the scores read from them, the model (with
its configuration version) and prompt version of each step, and its status: `QUEUED`, `AUDITING`, `OPTIMIZING`, `DONE` or
`FAILED` (with the error). The shipped prompts `default-offer_audit` and
`default-offer_optimization` are edited like any other prompt. The service adds a short contract to
each: what the input holds and the answer fields it reads.

### Jobs

Extraction, description generation, category import and the offer steps are **asynchronous**:

1. The request returns `202 Accepted` with a job ticket and a `Location` header.
2. Poll `GET /api/v1/jobs/{jobId}` until `status` is `SUCCEEDED` (follow `_links.result`) or
   `FAILED` (read `error`).

Further rules:

- **Resubmission:** an identical request while its job is active returns the same ticket
  (`reused: true`). A *different* request for the same product and kind is refused with
  `409 JOB_ALREADY_RUNNING`, and `relatedId` names the active job. A finished job is reused for an
  identical request too. A description request without `structuredDataVersion` is pinned to the
  latest version at submission, so it regenerates once newer structured data exists.
- **Retries:** transient failures (an unreachable server, a busy endpoint, a malformed model
  answer) are retried with exponential backoff, five attempts by default. Other failures end the
  job at once.
- **Stuck jobs:** a job left `RUNNING` by a crashed worker is requeued after 30 minutes. The late
  worker's result is then discarded.

## Walkthrough: from supplier data to an Allegro description

The examples use `curl` against `localhost:8080` and an LM Studio server at `10.0.0.5:1234`.

### 1. Configure models

```bash
# One endpoint...
curl -X PUT localhost:8080/api/v1/llm-endpoints/lmstudio -H 'Content-Type: application/json' \
  -d '{"provider": "LM_STUDIO", "baseUrl": "http://10.0.0.5:1234/v1", "maxConcurrency": 2}'

# ...what it offers...
curl localhost:8080/api/v1/llm-endpoints/lmstudio/remote-models

# ...two models on it...
curl -X PUT localhost:8080/api/v1/llm-models/qwen-vl -H 'Content-Type: application/json' \
  -d '{"endpoint": "lmstudio", "remoteModelId": "qwen2.5-vl-7b-instruct", "capabilities": ["VISION", "JSON_SCHEMA"]}'
curl -X PUT localhost:8080/api/v1/llm-models/bielik -H 'Content-Type: application/json' \
  -d '{"endpoint": "lmstudio", "remoteModelId": "bielik-11b-v2.3-instruct", "capabilities": ["JSON_SCHEMA"]}'

# ...check what really works...
curl -X POST 'localhost:8080/api/v1/llm-models/qwen-vl:test'

# ...and the stage defaults in one request (VISION and CATEGORY fall back to EXTRACTION)
curl -X PUT localhost:8080/api/v1/llm-defaults -H 'Content-Type: application/json' \
  -d '{"EXTRACTION": "qwen-vl", "DESCRIPTION": "qwen-vl", "POLISH": "bielik"}'
```

Every model is checked before anything changes, so one wrong name changes nothing. `null`
clears a stage; stages you leave out keep their default.

### 2. (Optional) Add a category prompt

```bash
curl -X POST localhost:8080/api/v1/prompts -H 'Content-Type: application/json' \
  -d '{"name": "etui-telefony", "stage": "DESCRIPTION", "body": "Piszesz opisy etui na telefony..."}'
curl -X PUT localhost:8080/api/v1/categories/257936/prompt -H 'Content-Type: application/json' \
  -d '{"prompt": "etui-telefony"}'
```

### 3. Import the Allegro category tree

The dump can be a JSON array, a `{"categories": [...]}` object or NDJSON (one category per line).
Each entry has an `id`, a `name`, a parent given as `parent.id` or `parentId`, and optionally a
`leaf` flag:

```json
[
  {"id": "3", "name": "Elektronika"},
  {"id": "4", "name": "Telefony i Akcesoria", "parent": {"id": "3"}},
  {"id": "257936", "name": "Szkła hartowane", "parentId": "4", "leaf": true}
]
```

```bash
curl -F file=@categories.json localhost:8080/api/v1/categories:import   # → 202, follow the job
```

Re-importing updates names and paths, and retires the categories that are no longer in the dump.

### 4. Extract structured data

```bash
curl -i -X PUT localhost:8080/api/v1/products/SKU-1/structured-data -H 'Content-Type: application/json' -d '{
  "sources": [
    {"supplierId": "hurtownia-a", "language": "de",
     "titles": ["Panzerglas für iPhone 16, 9H, 2 Stück"],
     "descriptions": ["Gehärtetes Glas, 0,33 mm, Härte 9H."],
     "images": [{"url": "https://cdn.supplier-a.example/p/123/1.jpg"}]},
    {"supplierId": "hurtownia-b",
     "titles": ["Tempered glass screen protector iPhone 16 (2-pack)"],
     "images": [{"url": "https://img.supplier-b.example/9981/main.jpg"}]}
  ]}'
# HTTP/1.1 202 Accepted
# Location: /api/v1/jobs/0f4c6a52-…
# {"jobId": "0f4c6a52-…", "status": "QUEUED", "reused": false, "_links": {"job": {"href": "/api/v1/jobs/0f4c6a52-…"}}}

curl localhost:8080/api/v1/jobs/0f4c6a52-…            # until "status": "SUCCEEDED"
curl localhost:8080/api/v1/products/SKU-1/structured-data
```

<a id="correct-facts"></a>Facts can be corrected with a JSON Merge Patch. A list sets a fact's
values and `null` removes the fact. The patch creates a new version:

```bash
curl -X PATCH localhost:8080/api/v1/products/SKU-1/structured-data \
  -H 'Content-Type: application/merge-patch+json' -d '{"color": ["przezroczysty"], "series": null}'
curl -X PUT localhost:8080/api/v1/products/SKU-1/category -H 'Content-Type: application/json' -d '{"categoryId": "257936"}'
```

### 5. Generate the description

```bash
curl -X PUT localhost:8080/api/v1/products/SKU-1/description -H 'Content-Type: application/json' \
  -d '{"polish": true, "templateMode": "AUTO"}'          # → 202, follow the job
curl localhost:8080/api/v1/products/SKU-1/description               # HAL JSON
curl 'localhost:8080/api/v1/products/SKU-1/description?format=html' > preview.html
```

All fields are optional:

- `structuredDataVersion`: which version to describe.
- `language`: only `pl-PL` is supported.
- `models`: a model per stage.
- `polish`: whether to proof-read.
- `templateMode`: `AUTO`, `FORCE_NEW` or `NONE`.

### 6. Hand it to Allegro

Upload the images to the offer gallery in Allegro, then tell the service the gallery URLs and
fetch the Allegro JSON:

```bash
curl -X PUT localhost:8080/api/v1/products/SKU-1/images/img-1/gallery-url -H 'Content-Type: application/json' \
  -d '{"url": "https://a.allegroimg.com/original/11/abc.jpg"}'
curl 'localhost:8080/api/v1/products/SKU-1/description?format=allegro'
# {"sections": [{"items": [{"type": "TEXT", "content": "<h1>…</h1><p>…</p>"}]},
#               {"items": [{"type": "TEXT", "content": "…"}, {"type": "IMAGE", "url": "https://a.allegroimg.com/…"}]}]}
```

Image ids belong to a structured-data version. If a later extraction reorders the images, the
service matches gallery URLs by image content, so older descriptions keep showing the right
pictures.

## API reference

All paths start with `/api/v1`. JSON responses carry HAL `_links`. See
[Swagger UI](#api-documentation-openapi--swagger-ui) for full request and response schemas.

### Structured data and descriptions

| Method | Path | Description |
|---|---|---|
| `PUT` | `/products/{externalId}/structured-data` | Extract structured data from supplier sources → `202` job |
| `GET` | `/products/{externalId}/structured-data` | Latest structured data |
| `GET` | `/products/{externalId}/structured-data/versions` | Version history, newest first, with counts |
| `GET` | `/products/{externalId}/structured-data/versions/{version}` | One version |
| `PATCH` | `/products/{externalId}/structured-data` | Correct facts (JSON Merge Patch) → new version |
| `PUT` | `/products/{externalId}/category` | Set the category → new version |
| `PUT` | `/products/{externalId}/images/{imageId}/gallery-url` | Set an image's Allegro gallery URL |
| `PUT` | `/products/{externalId}/description` | Generate a description → `202` job (`?model=` shorthand) |
| `GET` | `/products/{externalId}/description` | Latest description (`?format=hal\|allegro\|html`) |
| `GET` | `/products/{externalId}/description/versions` | Description history, newest first; `count` is the number of versions |
| `GET` | `/products/{externalId}/description/versions/{version}` | One description version (same formats) |

### Jobs

| Method | Path | Description |
|---|---|---|
| `GET` | `/jobs/{jobId}` | Job status, error and result link |
| `GET` | `/jobs?limit=50` | Recent jobs, newest first |

### Offer audit

| Method | Path | Description |
|---|---|---|
| `PUT` | `/offers/{offerId}` | Ingest an offer and start its audit; `200 unchanged` when nothing changed, `?force=true` to analyse anyway |
| `POST` | `/offers/{offerId}:reanalyse` | Analyse the latest content again as a new version, optionally with `{"models": {...}}` |
| `GET` | `/offers?limit=50` | The latest version of each offer with its score and status |
| `GET` | `/offers/{offerId}` | Latest version: content, status, audit, optimization hints |
| `GET` | `/offers/{offerId}/versions` | Every version with its score and status |
| `GET` | `/offers/{offerId}/versions/{n}` | One version |
| `GET` | `/offers/{offerId}/versions/{n}/images/{position}` | An inline image of that version |

### LLM configuration

| Method | Path | Description |
|---|---|---|
| `GET` | `/llm-endpoints` | List endpoints (keys never returned; `hasApiKey`) |
| `GET` / `PUT` / `DELETE` | `/llm-endpoints/{name}` | Read, create or update, delete (refused while models use it) |
| `GET` | `/llm-endpoints/{name}/remote-models` | Models the server offers (`/v1/models`) |
| `GET` | `/llm-models` | List models |
| `GET` / `PUT` / `DELETE` | `/llm-models/{name}` | Read, create or update, delete (refused while it is a stage default) |
| `POST` | `/llm-models/{name}:test` | Probe connectivity, JSON mode, JSON schema and vision |
| `GET` | `/llm-defaults` | Default model per stage |
| `PUT` | `/llm-defaults` | Set or clear several stage defaults at once (`{"STAGE": "model" or null}`) |
| `GET` | `/llm-config:export` | Endpoints, models and stage defaults as one file, without API keys |
| `POST` | `/llm-config:import` | Import such a file (multipart `file` or JSON body); only adds, never replaces |
| `PUT` / `DELETE` | `/llm-defaults/{stage}` | Set or clear a stage default |

### Prompts, categories and templates

| Method | Path | Description |
|---|---|---|
| `GET` / `POST` | `/prompts` | List prompts / create one with its first version |
| `GET` | `/prompts:export` | Every prompt with all versions, defaults and category assignments |
| `POST` | `/prompts:import` | Import such a file (multipart `file` or JSON body); only adds, never replaces |
| `GET` / `POST` | `/prompts/{name}/versions` | List versions / add a version |
| `GET` | `/prompts/{name}/versions/{version}` | One version |
| `POST` | `/prompts/{name}:make-default` | Make it the stage default |
| `POST` | `/categories:import` | Import the category dump (multipart `file`, or the dump as the body) → `202` job |
| `GET` | `/categories?parent=` | Children of `parent` (roots without it), each with its number of children |
| `GET` | `/categories?q=&limit=` | Search by name (case-insensitive) or exact id |
| `POST` | `/categories` | Add a category (`id`, `parentId`, `name`, `leaf`) |
| `PATCH` | `/categories/{id}` | Rename (paths below follow) or change `leaf` |
| `POST` | `/categories/{id}:retire` / `:restore` | Retire it with everything below / restore one category |
| `GET` | `/categories:export` | The whole tree in the import format |
| `GET` | `/categories/{id}` | One category with its path |
| `PUT` / `DELETE` | `/categories/{id}/prompt` | Assign / remove the category's description prompt |
| `GET` | `/categories/{id}/effective-prompt` | The prompt that applies, and where it is inherited from |
| `GET` / `PUT` / `DELETE` | `/categories/{id}/variant-keys` | Read, set, reset the collection variant keys |
| `GET` | `/templates?limit=&offset=` | List collection templates |
| `GET` | `/templates/{id}` | One template |
| `POST` | `/templates/{id}:retire` | Stop reusing a template |

## Errors

Errors are [RFC 9457 problem details](https://www.rfc-editor.org/rfc/rfc9457) with the media type
`application/problem+json`:

```json
{
  "type": "about:blank",
  "title": "JOB_ALREADY_RUNNING",
  "status": 409,
  "detail": "a EXTRACTION job is already active",
  "code": "JOB_ALREADY_RUNNING",
  "relatedId": "0f4c6a52-8d7e-4c1b-9f0e-2b6f1d3a9c11"
}
```

`code` is stable and meant for programs. `detail` is for people. `details` lists the individual
violations when there are several.

| Status | When | Typical codes |
|---|---|---|
| `400` | Malformed or invalid input | `INVALID_INPUT`, `UNSUPPORTED_LANGUAGE`, `IMAGE_INVALID`, `IMAGE_TOO_LARGE`, `CATEGORY_NOT_ASSIGNABLE`, `UNKNOWN_MODEL`, `UNKNOWN_ENDPOINT`, `WRONG_STAGE`, `MISSING_CAPABILITY`, `API_KEY_OVER_HTTP`, `FILE_TOO_LARGE` |
| `404` | Unknown product, version, job, model, endpoint, prompt, category or template | `NOT_FOUND` |
| `409` | Conflicting state | `JOB_ALREADY_RUNNING`, `VERSION_CLASH` (retry), `MISSING_GALLERY_URL`, `ENDPOINT_IN_USE`, `MODEL_IN_USE`, `PROMPT_EXISTS` |
| `422` | No usable model for a stage when a job resolves it | `NO_MODEL_CONFIGURED`, `MODEL_NOT_FOUND`, `ENDPOINT_NOT_FOUND`, `MISSING_CAPABILITY`, `API_KEY_OVER_HTTP` |

A failed job reports its error in the same shape under `error` in `GET /jobs/{jobId}`. Further
codes appear there:

- `TRANSIENT_FAILURE`: retries exhausted.
- `NO_TEXT`: no source has a title or a description.
- `MODEL_CALL_FAILED`: the server refused the request.
- `DESCRIPTION_INVALID`: the model output still broke Allegro's rules after the repair turn.
- `CATEGORY_DUMP_INVALID`: the dump could not be read.

## Configuration

Settings come from `pds-bootstrap/src/main/resources/application.yaml`. Override them with
environment variables or any other Spring Boot property source.

### Environment variables

| Variable | Default | Purpose |
|---|---|---|
| `PDS_ENCRYPTION_KEY` | – (required) | Base64 32-byte AES key encrypting stored LLM API keys. Generate it with `openssl rand -base64 32`, and keep it: losing it means re-entering every API key |
| `PDS_DB_URL` | `jdbc:postgresql://localhost:5432/pds` | JDBC URL |
| `PDS_DB_USER` / `PDS_DB_PASSWORD` | `pds` / `pds` | Database credentials |
| `PDS_BIND_ADDRESS` | `127.0.0.1` | Interface to listen on. Use an internal interface only |
| `PDS_PORT` | `8080` | HTTP port (API, admin UI, OpenAPI, actuator) |
| `PDS_WORKER_THREADS` | `4` | Job workers per instance |
| `PDS_STAGING_DIR` | `${java.io.tmpdir}/pds-staging` | Where uploaded category dumps wait for their job. Must be shared if instances share a database |
| `PDS_OPENAPI_ENABLED` | `true` | Serve `/v3/api-docs` and Swagger UI |
| `PDS_LLM_ALLOW_API_KEYS_OVER_HTTP` | `false` | Allow API keys for plain-http endpoints on other hosts. Only for a trusted network |

### Properties

| Property | Default | Purpose |
|---|---|---|
| `pds.worker.poll-interval` | `2s` | Idle wait between queue polls |
| `pds.worker.max-attempts` | `5` | Attempts before a transient failure becomes final |
| `pds.worker.base-backoff` | `15s` | First retry delay, doubled per attempt |
| `pds.worker.stale-after` | `30m` | `RUNNING` jobs older than this are requeued |
| `pds.images.max-bytes` | `15728640` (15 MiB) | Largest image download or inline image |
| `pds.images.max-pixels` | `40000000` | Largest decoded image (guards against decompression bombs) |
| `pds.images.timeout` | `20s` | Connect, headers and body deadline per image |
| `pds.images.allow-private-networks` | `false` | Allow image URLs on private or loopback addresses (for testing only) |
| `pds.images.dedupe-distance` | `6` | Perceptual-hash distance (of 64 bits) treated as the same image |
| `pds.llm.permit-wait` | `10m` | How long a model call waits for a free slot on its endpoint before failing as busy |
| `pds.suppliers.priorities` | `{}` | Conflict priority per supplier id; a higher number wins, e.g. `{hurtownia-a: 10, hurtownia-b: 5}` |
| `springdoc.*` | see `application.yaml` | OpenAPI and Swagger UI settings |
| `spring.servlet.multipart.max-file-size` | `200MB` | Largest category dump upload |

## Setting up LLM servers

Every server is reached through its OpenAI-compatible API. The provider only sets the default base
URL:

| Provider | Default base URL | Notes |
|---|---|---|
| `LM_STUDIO` | `http://localhost:1234/v1` | Load several models and register each as a model on one endpoint |
| `LLAMA_CPP` | `http://localhost:8080/v1` | `llama-server`. Start it with a vision projector (`--mmproj`) for `VISION` |
| `LITELLM` | `http://localhost:4000/v1` | A proxy in front of many models. Use the LiteLLM model names as `remoteModelId` |
| `OPENAI` | `https://api.openai.com/v1` | Needs an API key |
| `OPENAI_COMPATIBLE` | – | Anything else that speaks the OpenAI chat API; `baseUrl` is required |

**Recommendations:**

- **Run `:test` after adding a model.** It shows which of `JSON_SCHEMA`, `JSON_MODE` and `VISION`
  really work. Declare only those capabilities, because the service uses JSON schema when declared
  and falls back to JSON mode otherwise.
- **Pick models by stage.**
  - `VISION`: a vision-language model, for example Qwen2.5-VL.
  - `DESCRIPTION`: the strongest model you have for Polish.
  - `POLISH`: a Polish-native model such as Bielik works well.
- **Set `maxConcurrency` to what the server can run in parallel.** It is usually `1` for a
  single-GPU LM Studio or llama.cpp. Calls beyond the limit wait up to `pds.llm.permit-wait`.
- **API keys are encrypted at rest and never returned.** Updates may omit the key to keep the
  stored one. Keys are refused for `http://` endpoints on other hosts; use https, or set
  `PDS_LLM_ALLOW_API_KEYS_OVER_HTTP=true` on a trusted network, for example for LiteLLM on an
  internal host.

## Admin UI

`/admin` is a small server-rendered UI for the same operations:

- **Models**: endpoints (with their timeout and parallel requests), models (with *Test*), the
  server's model list, and every stage default in one form with one *Save*. *Download the models
  configuration* saves endpoints, models and defaults as one file, without API keys, and the
  import form reads such a file back, adding only what is missing.
- **Prompts**: create, version and make default; each prompt lists its versions, shows any of
  them and can make an old text the newest version again. Download all prompts as one file and
  import such a file.
- **Categories**: browse the tree level by level with subcategory counts and a breadcrumb,
  search by name, add, rename, mark as leaf, retire and restore; assign prompts, edit variant
  keys, import a dump and download the current tree.
- **Templates**: every collection template with its placeholders, a preview of its sections and
  a *Retire* button.
- **Products**: structured data, conflicts, images and the description preview. Both the
  structured data and the description show all their versions; click one to view it, and the
  description says which version of how many it is, and which model ran each stage: extraction,
  image reading and category choice for the structured data it describes, then writing and
  polishing.
- **Offers**: send an offer (title, description as Allegro JSON or HTML, image URLs or files,
  optional product and models), list offers with their scores, and open one to read its
  versions: the scores, issues and per-image findings of the audit, the proposed titles,
  description (rendered when its HTML is safe) and image actions, the service's checks, the full
  answers, and *Analyse the latest content again* with other models.
- **Jobs**: recent jobs and their errors.

## Operations

- **Deployment.** Run the `*-exec.jar` with JDK 25, or build an OCI image with
  `mvn -pl pds-bootstrap spring-boot:build-image`. Put it on an internal network only.
- **Health and metrics.** `/actuator/health`, `/actuator/info` and `/actuator/metrics`. Point load
  balancers and container probes at `/actuator/health`.
- **Several instances.** Instances can share one database:
  - workers claim jobs with `FOR UPDATE SKIP LOCKED`;
  - outcomes are fenced by attempt number;
  - prompt seeding tolerates concurrent starts.

  `PDS_STAGING_DIR` must then be on shared storage, because the instance that runs an import job
  may not be the one that received the upload.
- **Database.** Flyway migrates the schema at startup. Back up PostgreSQL as usual: all state is
  there, apart from uploads waiting in the staging directory.
- **Encryption key.** The key is needed to read stored API keys. To change it, re-enter the API
  keys after restarting with the new key.
- **Logs.** Standard Spring Boot logging. Job failures are logged with the job id, and the job
  keeps the error for `GET /jobs/{jobId}`.

## Security

- **No authentication or authorisation.** Anyone who can reach the port can change the
  configuration and read the data. Restrict the network accordingly, and disable the OpenAPI
  endpoints if wider audiences can reach the port.
- **Image fetching is protected against SSRF:**
  - only http and https are allowed;
  - private, loopback, link-local, CGNAT and cloud-metadata addresses are blocked after DNS
    resolution;
  - redirects are re-checked;
  - size, pixel and time limits apply.
- **API keys** are encrypted with AES-GCM using `PDS_ENCRYPTION_KEY`, never returned, and never
  sent over plain http to another host unless explicitly allowed.
- **No secrets in the repository.** Configure the encryption key and the database password through
  the environment.

## Architecture

The project uses a hexagonal (ports and adapters) structure. `pds-core` holds the domain and the
use cases, with no framework dependencies; an ArchUnit test enforces this. Adapters implement its
ports:

```
pds-core                     domain model, use cases, ports (no Spring, jOOQ or LangChain4j)
pds-adapter-persistence      PostgreSQL, jOOQ, Flyway; job queue
pds-adapter-llm              LangChain4j OpenAI-compatible client, JSON schemas, output parsing
pds-adapter-media            SSRF-safe image fetching, perceptual hashing
pds-adapter-category-import  Allegro category dump reader, upload staging
pds-adapter-rest             REST API, problem details, OpenAPI document
pds-adapter-ui               Thymeleaf admin UI
pds-bootstrap                Spring Boot application, wiring, job workers, shipped prompts
pds-e2e-tests                Whole service against Testcontainers PostgreSQL and a WireMock model server
```

```mermaid
flowchart LR
    A[Supplier sources] --> B[Identify product]
    B --> C[Text facts per source]
    B --> D[Fetch + dedupe images]
    D --> E[Vision facts per image<br/>PRODUCT vs CONTEXT]
    C --> F[Deterministic merge]
    E --> F
    F --> G[Assign category]
    G --> H[(Structured data vN)]
    H --> I{Template fits?}
    I -- yes --> J[Render template<br/>+ polish inflected values]
    I -- no --> K[Generate with category prompt]
    K --> L[Validate + 1 repair turn]
    L --> M[Polish, protected tokens]
    J --> N[(Description vM)]
    M --> N
    N --> O[HAL / Allegro JSON / HTML]
```

## Development

```bash
mvn verify                 # everything: unit, integration and e2e tests plus all quality gates
mvn verify -Pfast          # unit tests only: skips Checkstyle, PMD, CPD, SpotBugs, JaCoCo and the ITs
                           # (Error Prone and NullAway still run: they are part of compilation)
mvn -pl pds-core test      # the domain alone, no Docker needed
mvn sonar:sonar -Dsonar.host.url=… -Dsonar.token=…
```

**Quality gates**, all of them failing the build:

- **Error Prone and NullAway** (JSpecify mode) at compile time, with warnings treated as errors.
- **Checkstyle**, **PMD with CPD**, and **SpotBugs with FindSecBugs**. Justified exclusions are
  documented next to each rule in `config/`.
- **JaCoCo:** at least 90% line and branch coverage in the core and the adapters, merged across
  unit and integration tests.

**Tests:**

| Kind | Where | Runs with |
|---|---|---|
| Unit | `src/test/java/**/*Test.java` | `surefire`; the core uses in-memory fakes from `pds-core` test fixtures |
| Integration | `**/*IT.java` | `failsafe`; real PostgreSQL in Testcontainers, WireMock model servers |
| End-to-end | `pds-e2e-tests` | The whole Spring Boot application over HTTP, including the OpenAPI contract check |

**CI.** GitHub Actions (`.github/workflows/ci.yml`) runs `mvn verify` on every push and pull
request.

**Conventions:**

- The core never imports adapter or framework types. Each new integration is a port in
  `pds-core/.../port/out` plus an adapter module.
- Packages are `@NullMarked`; use `@Nullable` where `null` is allowed.
- Every operation added to a controller needs `@Operation` (summary and tag), otherwise the
  end-to-end OpenAPI test fails.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| The service does not start: encryption key | Set `PDS_ENCRYPTION_KEY` to a base64 32-byte key |
| `422 NO_MODEL_CONFIGURED` | No default model for the stage: `PUT /llm-defaults/{stage}` |
| `400 MISSING_CAPABILITY` when setting a default | Declare the capability (e.g. `VISION`) on the model, after checking it with `:test` |
| `400`/`422 API_KEY_OVER_HTTP` | The endpoint is plain http on another host and has an API key: use https, or allow it with `PDS_LLM_ALLOW_API_KEYS_OVER_HTTP=true` |
| Jobs end with `TRANSIENT_FAILURE` "busy" | More parallel calls than `maxConcurrency` for longer than `pds.llm.permit-wait`: raise either one, or add workers on another server |
| `needsCategory: true` after extraction | The structured data's warnings give the reason. Import the category dump if none was found; otherwise set it: `PUT …/category` |
| `409 MISSING_GALLERY_URL` for `format=allegro` | Set gallery URLs for the images the description uses: `PUT …/images/{imageId}/gallery-url` |
| Images missing from structured data | See `warnings`: blocked address, too large, not an image, or duplicate of another image |
| A sibling did not reuse a template | The templatizer refused (see the job's warnings), the facts differ in a non-variant key, or `templateMode` was `NONE` |
| `/swagger-ui.html` returns 404 | `PDS_OPENAPI_ENABLED` is `false` |
