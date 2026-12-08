package pl.descgen.rest;

/** Example payloads shown in the OpenAPI document; responses are abridged where marked. */
final class ApiExamples {

    static final String EXTRACTION_REQUEST = """
            {
              "sources": [
                {
                  "supplierId": "hurtownia-a",
                  "language": "de",
                  "titles": ["Panzerglas für iPhone 16, 9H, 2 Stück"],
                  "descriptions": ["Gehärtetes Glas, 0,33 mm, Härte 9H, blasenfreie Montage."],
                  "images": [{"url": "https://cdn.supplier-a.example/p/123/1.jpg"}]
                },
                {
                  "supplierId": "hurtownia-b",
                  "titles": ["Tempered glass screen protector iPhone 16 (2-pack)"],
                  "images": [
                    {"url": "https://img.supplier-b.example/9981/main.jpg"},
                    {"url": "https://img.supplier-b.example/9981/phone.jpg"}
                  ]
                }
              ]
            }""";

    static final String TICKET = """
            {
              "jobId": "0f4c6a52-8d7e-4c1b-9f0e-2b6f1d3a9c11",
              "status": "QUEUED",
              "reused": false,
              "_links": {"job": {"href": "/api/v1/jobs/0f4c6a52-8d7e-4c1b-9f0e-2b6f1d3a9c11"}}
            }""";

    static final String JOB = """
            {
              "id": "0f4c6a52-8d7e-4c1b-9f0e-2b6f1d3a9c11",
              "type": "EXTRACTION",
              "externalId": "SKU-1",
              "status": "SUCCEEDED",
              "attempts": 1,
              "error": null,
              "createdAt": "2026-11-29T10:00:00Z",
              "finishedAt": "2026-11-29T10:00:41Z",
              "_links": {
                "self": {"href": "/api/v1/jobs/0f4c6a52-8d7e-4c1b-9f0e-2b6f1d3a9c11"},
                "result": {"href": "/api/v1/products/SKU-1/structured-data/versions/1"}
              }
            }""";

    static final String STRUCTURED_DATA = """
            {
              "externalId": "SKU-1",
              "version": 1,
              "categoryId": "257936",
              "needsCategory": false,
              "contentHash": "9b0c…",
              "facts": [
                {"key": "productType", "values": ["szkło hartowane"], "unit": null, "confidence": 0.95,
                 "provenance": [{"supplierId": "hurtownia-a", "field": "TITLE"}]},
                {"key": "hardness", "values": ["9H"], "unit": null, "confidence": 0.9,
                 "provenance": [{"supplierId": "hurtownia-a", "field": "DESCRIPTION"}]},
                {"key": "compatibleModels", "values": ["iPhone 16"], "unit": null, "confidence": 1.0,
                 "provenance": [{"supplierId": "hurtownia-a", "field": "TITLE"},
                                {"supplierId": "hurtownia-b", "field": "TITLE"}]}
              ],
              "conflicts": [],
              "images": [
                {"id": "img-1", "role": "PRODUCT_ONLY", "depicts": ["screen protector"], "width": 1200,
                 "height": 1200, "mediaType": "image/jpeg", "galleryUrl": null, "allowedInDescription": true,
                 "sourceUrls": ["https://cdn.supplier-a.example/p/123/1.jpg",
                                "https://img.supplier-b.example/9981/main.jpg"]}
              ],
              "warnings": ["image https://img.supplier-b.example/9981/phone.jpg: facts about the phone ignored"],
              "models": {"EXTRACTION": "qwen-vl", "VISION": "qwen-vl"},
              "createdAt": "2026-11-29T10:00:41Z",
              "_links": {
                "self": {"href": "/api/v1/products/SKU-1/structured-data/versions/1"},
                "latest": {"href": "/api/v1/products/SKU-1/structured-data"},
                "description": {"href": "/api/v1/products/SKU-1/description"}
              }
            }""";

    static final String FACT_PATCH = """
            {"color": ["czarny"], "compatibleModels": ["iPhone 16", "iPhone 16 Pro"], "series": null}""";

    static final String DESCRIPTION_REQUEST = """
            {"polish": true, "templateMode": "AUTO", "models": {"DESCRIPTION": "writer", "POLISH": "bielik"}}""";

    static final String DESCRIPTION = """
            {
              "externalId": "SKU-1",
              "version": 1,
              "status": "READY",
              "language": "pl-PL",
              "stale": false,
              "structuredDataVersion": 1,
              "title": "Szkło hartowane 9H do iPhone 16, 2 szt.",
              "titleLength": 39,
              "description": {"sections": [
                {"items": [{"type": "TEXT", "content": "<h1>Szkło hartowane 9H do iPhone 16 🛡️</h1><p>…</p>"}]},
                {"items": [{"type": "TEXT", "content": "<h2>Twardość 9H</h2><p>…</p>"},
                           {"type": "IMAGE", "imageId": "img-1"}]}
              ]},
              "sectionMeta": [{"index": 0, "sectionKey": "intro", "kind": "INTRO"}],
              "validationWarnings": [],
              "generation": {"promptVersion": "default-description@1", "polished": true, "fromTemplate": false,
                             "repairTurns": 0, "models": {"DESCRIPTION": "writer", "POLISH": "bielik"}},
              "_links": {
                "self": {"href": "/api/v1/products/SKU-1/description/versions/1"},
                "describedby": {"href": "/api/v1/products/SKU-1/structured-data/versions/1",
                                "name": "structured-data", "type": "application/json"},
                "alternate": [
                  {"href": "/api/v1/products/SKU-1/description/versions/1?format=allegro", "name": "allegro"},
                  {"href": "/api/v1/products/SKU-1/description/versions/1?format=html", "name": "html"}
                ]
              }
            }""";

    static final String ALLEGRO = """
            {"sections": [
              {"items": [{"type": "TEXT", "content": "<h1>Szkło hartowane 9H do iPhone 16 🛡️</h1><p>…</p>"}]},
              {"items": [{"type": "TEXT", "content": "<h2>Twardość 9H</h2><p>…</p>"},
                         {"type": "IMAGE", "url": "https://a.allegroimg.com/original/11/abc.jpg"}]}
            ]}""";

    static final String ENDPOINT_REQUEST = """
            {"provider": "LM_STUDIO", "baseUrl": "http://10.0.0.5:1234/v1", "maxConcurrency": 2}""";

    static final String MODEL_REQUEST = """
            {"endpoint": "lmstudio", "remoteModelId": "qwen2.5-vl-7b-instruct", "temperature": 0.2,
             "capabilities": ["VISION", "JSON_SCHEMA"]}""";

    static final String STRUCTURED_VERSIONS = """
            {
              "externalId": "GLASS-IP16-BLACK",
              "count": 2,
              "versions": [
                {"version": 2, "createdAt": "2026-12-01T10:15:00Z", "categoryId": "10532", "facts": 14,
                 "conflicts": 0, "warnings": 0,
                 "_links": {"self": {"href": "/api/v1/products/GLASS-IP16-BLACK/structured-data/versions/2"}}},
                {"version": 1, "createdAt": "2026-12-01T10:02:11Z", "categoryId": null, "facts": 14,
                 "conflicts": 1, "warnings": 1,
                 "_links": {"self": {"href": "/api/v1/products/GLASS-IP16-BLACK/structured-data/versions/1"}}}
              ]
            }
            """;

    static final String DESCRIPTION_VERSIONS = """
            {
              "externalId": "GLASS-IP16-BLACK",
              "count": 1,
              "versions": [
                {"version": 1, "createdAt": "2026-12-01T10:20:42Z",
                 "title": "Szkło hartowane 9H do iPhone 16 czarne", "language": "pl-PL",
                 "structuredDataVersion": 2, "promptVersion": "default-description@1", "templateId": null,
                 "_links": {
                   "self": {"href": "/api/v1/products/GLASS-IP16-BLACK/description/versions/1"},
                   "describedby": {"href": "/api/v1/products/GLASS-IP16-BLACK/structured-data/versions/2"}}}
              ]
            }
            """;

    static final String STAGE_DEFAULTS = """
            {"EXTRACTION": "qwen36", "VISION": "gpt61terra", "CATEGORY": null, "DESCRIPTION": "gpt62sol",
             "POLISH": "bielik"}
            """;

    static final String CATEGORY_CREATE = """
            {"id": "330001", "parentId": "10532", "name": "Szkła na aparat", "leaf": true}
            """;

    static final String OFFER_REQUEST = """
            {
              "title": "Szkło hartowane Spigen AluminaCore do iPhone 16 Pro",
              "description": {"sections": [{"items": [{"type": "TEXT",
                "content": "<h1>Szkło hartowane Spigen</h1><p>Ochrona ekranu iPhone 16 Pro.</p>"}]}]},
              "images": [
                {"url": "https://a.allegroimg.com/original/11/abc.jpg"},
                {"base64": "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6k\
            gAAAABJRU5ErkJggg==", "mediaType": "image/png"}
              ],
              "category": {"id": "10532"},
              "productId": "SKU-12345",
              "models": {"OFFER_AUDIT": "gpt", "OFFER_OPTIMIZATION": "gpt"},
              "force": false
            }""";

    static final String OFFER_SUBMISSION = """
            {
              "offerId": "17283946501",
              "version": 3,
              "status": "QUEUED",
              "unchanged": false,
              "jobId": "0f4c6a52-8d7e-4c1b-9f0e-2b6f1d3a9c11",
              "_links": {
                "version": {"href": "/api/v1/offers/17283946501/versions/3"},
                "job": {"href": "/api/v1/jobs/0f4c6a52-8d7e-4c1b-9f0e-2b6f1d3a9c11"}
              }
            }""";

    static final String OFFER_VERSION = """
            {
              "offerId": "17283946501",
              "version": 3,
              "status": "DONE",
              "error": null,
              "forced": false,
              "createdAt": "2026-12-08T10:00:00Z",
              "contentHash": "5e1d…",
              "models": {"OFFER_AUDIT": "gpt"},
              "content": {"title": "Szkło hartowane Spigen AluminaCore do iPhone 16 Pro",
                "description": {"sections": []},
                "images": [{"position": 0, "url": "https://a.allegroimg.com/original/11/abc.jpg"}],
                "category": "10532", "productId": "SKU-12345", "productDataVersion": 4},
              "audit": {"model": "gpt", "modelVersion": 2, "prompt": "default-offer_audit@1",
                "at": "2026-12-08T10:00:40Z",
                "checks": [], "qualityScore": 74, "titleScore": 82, "descriptionScore": 70, "galleryScore": null,
                "classification": "MINOR", "recommendedAction": "IMPROVE_DESCRIPTION", "scoreScope": "TEXT_ONLY",
                "result": {"offer_id": "17283946501", "issues": []}},
              "optimization": {"model": "gpt", "modelVersion": 2, "prompt": "default-offer_optimization@1",
                "at": "2026-12-08T10:01:30Z", "checks": [], "action": "IMPROVE_DESCRIPTION", "proposedTitle": null,
                "result": {"offer_id": "17283946501", "proposed_description": {"sections": []}}},
              "_links": {"self": {"href": "/api/v1/offers/17283946501/versions/3"},
                "versions": {"href": "/api/v1/offers/17283946501/versions"}}
            }""";

    private ApiExamples() {
    }
}
