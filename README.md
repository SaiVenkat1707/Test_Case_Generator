# Test Case Generator (OpenAPI → Tests + Coverage)

This project generates API test cases from an **OpenAPI JSON/YAML** specification:
- Rule-based tests (Java)
- Semantic/LLM tests (Python AI service using LangChain)
- Artifacts (Postman collection, JUnit, REST Assured)
- Coverage report (JSON + HTML)

## Architecture (local)
- **Spring Boot (Java)**: upload spec, parse, generate tests, call Python AI, generate artifacts + coverage, serve the UI
- **Python AI service**: receives parsed endpoint metadata and returns semantic test cases (LangChain + Google Gemini)

## Requirements
- JDK 17+ (project uses Java 17)
- Python 3.10+ for the AI service (recommended)
- Maven + IntelliJ IDEA (for Java development)

## 1) Start the Python AI service
From the project root:

```bash
cd ai-service
pip install -r requirements.txt

# Optional but needed for semantic tests:
# set GEMINI_API_KEY=your_key
# Optional override (default is gemini-flash-latest):
# set LLM_MODEL=gemini-flash-latest
# Optional: cap semantic tests (omit to auto-scale with API size, ~10 per endpoint, max 500)
# set MAX_LLM_TESTS=120
# Critique is ON by default (set false to skip for speed)
# set LLM_CRITIQUE_ENABLED=false
# Retries if the model returns bad JSON (default 3)
# set LLM_GENERATION_ATTEMPTS=3
# If the model still returns nothing, structured fallback tests are added (default on)
# set SEMANTIC_FALLBACK_ON_EMPTY=false
# set LLM_TEMPERATURE=0.15

uvicorn main:app --host 0.0.0.0 --port 8001
```

If `GEMINI_API_KEY` (or `GOOGLE_API_KEY`) is not set, semantic tests will be empty, but the pipeline still runs with rule-based tests.

**If Java shows `Read timed out` when calling the AI service:** the backend **did** connect; Gemini + critique can exceed old timeouts. Defaults are now 10 minutes (`AI_SERVICE_READ_TIMEOUT_MS` in `application.yml`). For huge specs, set `LLM_CRITIQUE_ENABLED=false` in the AI terminal to cut wait time.

## 2) Start the Spring Boot backend
In `IntelliJ` run `TestCaseGeneratorApplication`, or use:

```bash
# Optionally point Spring Boot to a different AI service URL
# set AI_SERVICE_URL=http://localhost:8001
mvn spring-boot:run
```

## 3) Use the website UI
Open in a browser:
 - `http://localhost:8080/`

Workflow:
1. Upload an OpenAPI spec (`.json`, `.yaml`, `.yml`)
2. Click **Upload**
3. Click **Generate Tests**
4. View counts + coverage
5. Click **Download Tests ZIP**

## Output locations
Per `specId`, results are stored under:

- `storage/specs/{specId}/openapi.json|yaml|yml`
- `storage/tests/{specId}/artifacts/`
- `storage/tests/{specId}/tests.zip`
- `storage/coverage/{specId}/coverage_report.json`
- `storage/coverage/{specId}/coverage_report.html`

## Backend API (for Postman / debugging)
- `POST /upload-spec` (multipart form-data, field name: `file`)
- `POST /generate-tests` (body: `{ "specId": "..." }`)
- `GET /coverage/{specId}`
- `GET /coverage/{specId}/html`
- `GET /download-tests/{specId}`

