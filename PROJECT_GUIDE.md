# Test Case Generator — Project Guide

This document describes **what the system does**, **what technologies it uses**, and **how the pieces fit together** so you can walk through the design in an interview or demo as if you built it yourself.

**Maintenance:** After **major design changes** (parsing, generators, artifacts, AI contract, or pipeline behavior), update this file so it stays the single source of truth for “how to explain the project.”

---

## One-sentence pitch

You upload an **OpenAPI 3** spec (JSON or YAML); the app **parses** it into structured endpoint metadata (paths, params, request **media types**, **OAuth scopes**, response codes, auth), **generates tests two ways**—**rule-based** cases in Java (happy path, negatives, boundaries, auth variants, query/body validation) plus **semantic / LLM** cases from a **Python** service (Google **Gemini**), then **merges, validates, deduplicates**, computes **coverage**, and **exports** Postman, JUnit, REST Assured (with **JSON vs `application/x-www-form-urlencoded`** as appropriate), plus JSON—all behind a **Spring Boot** REST API and a **static** web UI.

---

## Tech stack (what is used)

| Layer | Technology | Role |
|--------|------------|------|
| Backend | **Java 17**, **Spring Boot 3.3.x** | REST API, file storage, orchestration, parsing, rule tests, artifacts |
| HTTP client | **Spring `RestClient`** | Calls the Python AI service with configurable connect/read timeouts |
| JSON/YAML | **Jackson** (`jackson-databind`, `jackson-dataformat-yaml`) | Parse OpenAPI files; serialize test cases and coverage |
| Validation | **`spring-boot-starter-validation`** | Request DTOs (e.g. `GenerateTestsRequest`) |
| DTOs | **Lombok** | Less boilerplate on models like `TestCaseDefinition` |
| AI service | **Python 3.10+**, **FastAPI**, **Uvicorn** | HTTP server for `/semantic-tests` and `/health` |
| LLM | **`langchain-google-genai`** → **`ChatGoogleGenerativeAI`** | Gemini for generating and optionally critiquing semantic tests |
| Frontend | **Static HTML/CSS/JS** (`src/main/resources/static/`) | Served by Spring; calls the same REST endpoints |
| Build | **Maven** | `pom.xml` pins Spring Boot parent to a **literal** version (e.g. `3.3.3`) so CLI builds resolve reliably |

**Environment variables (typical)**

- **Java / Spring** (`src/main/resources/application.yml`): `AI_SERVICE_URL`, `AI_SERVICE_CONNECT_TIMEOUT_MS`, `AI_SERVICE_READ_TIMEOUT_MS`, `artifact.api-base-url`.
- **Python** (`ai-service`): `GEMINI_API_KEY` or `GOOGLE_API_KEY`, optional `LLM_MODEL`, `MAX_LLM_TESTS`, `LLM_CRITIQUE_ENABLED`, `LLM_GENERATION_ATTEMPTS`, `SEMANTIC_FALLBACK_ON_EMPTY`, `LLM_TEMPERATURE`, etc.

---

## High-level architecture

```mermaid
flowchart LR
  UI[Browser UI] -->|multipart + JSON| SB[Spring Boot]
  SB --> Parse[OpenApiParser]
  SB --> Rules[RuleBasedTestGenerator]
  SB --> Samples[SampleValueGenerator]
  SB --> AI[AiServiceClient]
  AI --> Py[FastAPI ai-service]
  Py --> Gemini[Gemini API]
  SB --> Dedupe[TestCaseDeduplicator]
  SB --> Val[Validator]
  SB --> Cov[CoverageAnalyzer]
  SB --> Art[ArtifactGenerator]
  SB --> Zip[DirectoryZipper]
  SB --> Disk[(storage/)]
```

- **Single source of truth** for “what the API is”: parsed **`ApiMetadata`** (endpoints with path, method, param encoding, request schema + **primary `mediaType`**, response codes, **`authenticationRequired`**, **`securityScopes`**).
- **Two generators** feed one unified model: **`TestCaseDefinition`** with a **`type`** field: **`POSITIVE`**, **`NEGATIVE`**, **`EDGE_CASE`** (deterministic Java rules) or **`SEMANTIC`** (LLM). Optional **`expected.bodyContains`** for substring checks in generated REST Assured.

---

## End-to-end pipeline (what happens when you click “Generate”)

1. **Upload** (`POST /upload-spec`): file saved under `storage/specs/{specId}/openapi.{json|yaml|yml}`; client gets a `specId` (UUID).
2. **Generate** (`POST /generate-tests` with `{ "specId": "..." }`):
   - **Parse** (`OpenApiParser`) → **`ApiMetadata`**:
     - Walks `paths` × HTTP methods; parameters (`query` / `header` / …) with type hints.
     - **`requestBody`**: chooses a **primary media type** and schema: prefers **`application/x-www-form-urlencoded`**, then **`multipart/form-data`**, then **`application/json`** when multiple `content` entries exist (important for APIs like Slack). Wrapper map includes `required`, `schema`, **`mediaType`**.
     - **`security`**: merges **operation** `security` with **global** `security` from the root **only when the operation does not define `security`**; an explicit **`security: []`** on an operation **opts out** of global auth (OpenAPI 3 semantics).
     - Collects **OAuth / scope names** from security requirement objects into **`securityScopes`** per endpoint.
     - Resolves local **`#/components/...` `$ref`** for schemas used in params and bodies.
   - **Rule-based tests** (`RuleBasedTestGenerator` + **`SampleValueGenerator`** + **`ExpectedResponseHints`**): each case is tagged **`POSITIVE`**, **`NEGATIVE`**, or **`EDGE_CASE`** (descriptions prefixed `[POSITIVE]` / `[NEGATIVE]` / `[EDGE_CASE]`). Examples:
     - **`POSITIVE`**: valid happy path; value **inside** min/max or length (not only 200 spam—multiple distinct success scenarios when constraints exist).
     - **`NEGATIVE`**: wrong HTTP method; bad query param; **missing / empty required query**; missing / empty / invalid **email** (when `format: email` or field name suggests it); **empty body**; **missing required body field** (per required property, up to a cap); **wrong JSON type**; **value outside** min/max/length; **invalid Bearer**, **expired JWT-shaped** token, **missing auth**, **insufficient OAuth scopes**; explicit **empty `channel_id`-style** id when the first required field name contains `channel`.
     - **`EDGE_CASE`**: value **exactly on** min/max numeric boundary or **exact** minLength/maxLength string (valid boundary).
     - **`SampleValueGenerator`**: arrays as **lists of IDs** (e.g. users), **Unix timestamps** for `*_ts` / `expiration` with min/max when present, **format**-aware email/date-time/uuid, not a single `"sample_value"` for everything.
     - **Client errors (4xx)**: best-effort **`bodyContains`: `["error"]`** so generated REST Assured can assert a JSON error body substring (heuristic).
     - **`Content-Type`** matches **`requestMediaType`** for writes.
   - **Semantic tests** (`AiServiceClient` → `POST {AI_SERVICE_URL}/semantic-tests`): Python returns tests with **`type`: `"SEMANTIC"`** only; Gemini fills diverse scenarios when `GEMINI_API_KEY` is set.
   - **Deduplicate** (`TestCaseDeduplicator`): fingerprint = method + path + status + description; on conflict, **prefer `SEMANTIC`** over deterministic types.
   - **Validate / prune** (`Validator`): **`POSITIVE`** and **`EDGE_CASE`** must use an **expected status listed** for that path+method operation. **`NEGATIVE`** is **kept even when 4xx/405 are omitted** from the spec (common). **`SEMANTIC`** is not pruned on undocumented statuses. **Endpoint matching**: negatives that use a **different HTTP method** on the same path (wrong-method tests) still match the spec **by path** so they are not dropped.
   - **Coverage** (`CoverageAnalyzer`): endpoint / response-code / method metrics and pair counts.
   - **Artifacts** (`ArtifactGenerator`): writes `test-cases.json`, Postman collection, JUnit + REST Assured sources. For **`application/x-www-form-urlencoded`**, Postman uses **urlencoded** body mode; generated REST Assured uses **`ContentType.URLENC`** and **`.formParam(...)`** instead of sending JSON. Optional **`expected.bodyContains`** becomes chained **`.body(containsString(...))`** in generated REST Assured when present.
   - **ZIP** (`DirectoryZipper`): `tests.zip` under `storage/tests/{specId}/`.
   - **Coverage files**: JSON + HTML under `storage/coverage/{specId}/`.
3. Response JSON includes counts, coverage summary, preview, **`aiServiceStatus` / `aiServiceMessage`**, artifact links.

---

## Important Java components (where to look)

| Concern | Class / package | Notes |
|--------|------------------|--------|
| REST | `controller/TestCaseController.java` | Upload, generate, coverage, ZIP download; safe error bodies on storage failure |
| Orchestration | `service/impl/TestCaseGeneratorServiceImpl.java` | Full pipeline; storage dirs; coverage HTML snippet |
| OpenAPI → model | `parser/OpenApiParser.java` | Media-type priority, `security` + global merge + `security: []`, scopes, `$ref`, request body wrapper with `mediaType` |
| Rule tests | `generator/RuleBasedTestGenerator.java` | `POSITIVE` / `NEGATIVE` / `EDGE_CASE` matrix; per-field negatives (capped); auth/query/body |
| Sample values | `generator/SampleValueGenerator.java` | Arrays, timestamps, `format`, channel/user IDs |
| Response hints | `generator/ExpectedResponseHints.java` | Optional `bodyContains` for 4xx JSON |
| HTTP → AI | `ai/AiServiceClient.java` | Long read timeout; semantic result status + message when empty or unreachable |
| Dedup | `validation/TestCaseDeduplicator.java` | LinkedHashMap order; prefer `SEMANTIC` on conflict |
| Prune | `validation/Validator.java` | Structural defaults; endpoint existence; documented status for **POSITIVE/NEGATIVE/EDGE_CASE** only |
| Coverage | `coverage/CoverageAnalyzer.java` | Endpoint / status / method metrics |
| Export | `artifact/ArtifactGenerator.java` | Postman v2.1; JUnit + REST Assured with JSON **or** form body; optional `bodyContains` assertions |
| ZIP | `util/DirectoryZipper.java` | Bundles artifact folder |
| Errors | `api/ApiErrorHandler.java` | `{ error: { code, message } }`; non-blank messages |
| Core model | `model/TestCaseDefinition.java` | `TestType`: **`POSITIVE` \| `NEGATIVE` \| `EDGE_CASE` \| `SEMANTIC`** (legacy JSON **`RULE_BASED`** deserializes as **`POSITIVE`**) |
| API shape | `model/ApiMetadata.java` | `Endpoint` includes **`securityScopes`**, **`requestMediaType`** |

---

## Python AI service (what it does)

- **Endpoint**: `POST /semantic-tests` — body is **`ApiMetadata`** (Pydantic), response is a list of test cases.
- **Endpoint model** aligns with Java: optional **`securityScopes`**, **`requestMediaType`** per endpoint.
- **`TestCaseExpected`**: **`status`** plus optional **`bodyContains`** (list of substrings) for richer exports when the model fills them.
- **Model**: `ChatGoogleGenerativeAI` with `GEMINI_API_KEY` or `GOOGLE_API_KEY`. If no key, returns `[]` (pipeline still runs on rule-based tests only).
- **Budget**: Default semantic cap scales with API size (~10 per endpoint, max 500) unless `MAX_LLM_TESTS` is set.
- **Robustness**: Markdown stripping; JSON array/object extraction; wrapper keys like `tests`, `testCases`; path/method normalization; strict + fuzzy path matching; optional **critique + refine**; **fallback** semantic-shaped tests if the model returns nothing usable.
- **Prompts**: Ask for **diverse** semantic tests (validation, auth, boundaries, form-aware bodies when `requestMediaType` is form-urlencoded).
- **Run**: `cd ai-service && pip install -r requirements.txt && uvicorn main:app --host 0.0.0.0 --port 8001`

---

## Data model (mental model)

- **`ApiMetadata.Endpoint`**: `path`, `method`, `parameters` (encoded strings with `name@in|required=|type=`), **`requestSchema`** (map: `required`, `schema`, **`mediaType`**), `responseCodes`, **`authenticationRequired`**, **`securityScopes`**, **`requestMediaType`** (redundant convenience copy of the body’s primary media type).
- **`TestCaseDefinition`**: `description`, `input`, `expected` (**`status`**, optional **`bodyContains`**), **`type`**: **`POSITIVE`** (valid scenarios), **`NEGATIVE`** (missing fields, wrong types, bad auth, out-of-range), **`EDGE_CASE`** (exactly on min/max boundary), **`SEMANTIC`** (LLM-only). Legacy **`"RULE_BASED"`** in JSON maps to **`POSITIVE`** on import.

This JSON shape is shared between Java and Python so LLM output deserializes on the JVM.

---

## Design decisions you can explain

1. **Why two services?** Java handles parsing, validation, and codegen; Python + LangChain isolates LLM prompts and model swaps.
2. **Why prefer `application/x-www-form-urlencoded` in the parser?** Many real APIs (e.g. Slack) expose form bodies alongside JSON; choosing form when both exist avoids sending JSON bodies to form-only endpoints.
3. **Why long AI read timeout?** Gemini + retries + critique can run for minutes; short timeouts looked like “connection failed” when the TCP path was fine.
4. **Why not require documented status for semantic tests?** Specs often omit 4xx/5xx; pruning semantic tests on documented codes removed almost all LLM cases from exports.
5. **Why dedupe prefers semantic?** When rules and the model overlap, keeping the LLM case preserves variety in downloads.
6. **`Map.of` / null `schema`:** `Map.of` forbids null values; request bodies with `content` but no resolvable schema use a **`HashMap`** placeholder (see `OpenApiParser`).
7. **`security: []` on an operation:** Must **not** inherit global security—otherwise “public” operations would incorrectly get auth-only tests.
8. **Tests vs real AI:** `src/test/resources/application.yml` points **`AI_SERVICE_URL`** at an unused port with **short timeouts** so **`mvn test`** does not block on Gemini or a local AI process.

---

## REST API (quick reference)

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/health` | Liveness |
| POST | `/upload-spec` | Multipart `file` → `{ specId }` |
| POST | `/generate-tests` | JSON `{ "specId" }` → counts, coverage, preview, AI status |
| GET | `/coverage/{specId}` | Coverage JSON |
| GET | `/coverage/{specId}/html` | Coverage HTML |
| GET | `/download-tests/{specId}` | `tests.zip` |

---

## On-disk layout

- `storage/specs/{specId}/` — original spec  
- `storage/tests/{specId}/artifacts/` — JSON, Postman, Java sources  
- `storage/tests/{specId}/tests.zip` — download bundle  
- `storage/coverage/{specId}/coverage_report.json` and `.html`

---

## How to run locally (demo script)

1. Start AI service (optional for semantic tests): port **8001**, set API key if you want LLM output.  
2. Start Spring Boot: default **8080**, UI at `http://localhost:8080/`.  
3. Upload spec → Generate → inspect counts and coverage → download ZIP.

---

## Testing

- **`ApiFlowControllerTest`**, **`BackendFlowVerificationTest`**: end-to-end controller and service flows.
- **`src/test/resources/application.yml`**: overrides AI URL/timeouts so tests **fail fast** without a running Python service or long LLM calls.
- After parsing or generator changes, run **`mvn test`** (or the IDE test runner).

---

## Files worth mentioning in a walkthrough

- `pom.xml` — dependencies; Spring Boot parent version.  
- `src/main/resources/application.yml` — AI URL, timeouts, artifact base URL.  
- `src/test/resources/application.yml` — test-only AI settings (fast fail).  
- `src/main/resources/static/app.js` — UI; error shapes from Spring.  
- `ai-service/main.py` — prompts, parsing, critique, fallback.  
- `README.md` — short run instructions.  
- **`PROJECT_GUIDE.md`** (this file) — architecture and design narrative for demos and interviews.

---

## Known limits (be honest in reviews)

- **Full JSON Schema validation of responses** is not code-generated yet; **`bodyContains`** is an optional **substring** hook for light response checks.
- **`multipart/form-data`** is not given the same special-case treatment as **urlencoded** in artifacts (only JSON vs **x-www-form-urlencoded**).

---

*Update this guide whenever you change parsing rules, generator behavior, artifact output, or the Java/Python contract for `ApiMetadata` / `TestCaseDefinition`.*
