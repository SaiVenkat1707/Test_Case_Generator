import os
import json
import re
from urllib.parse import urlparse
from typing import Any, Dict, List, Optional, Set, Tuple

from fastapi import FastAPI
from pydantic import BaseModel, ConfigDict, Field

from langchain_google_genai import ChatGoogleGenerativeAI


class Endpoint(BaseModel):
    path: str
    method: str
    parameters: Optional[List[str]] = None
    requestSchema: Optional[Any] = None
    responseCodes: Optional[List[int]] = None
    authenticationRequired: bool = False
    securityScopes: Optional[List[str]] = None
    requestMediaType: Optional[str] = None


class ApiMetadata(BaseModel):
    endpoints: List[Endpoint] = Field(default_factory=list)


class TestCaseInput(BaseModel):
    body: Dict[str, Any] = Field(default_factory=dict)
    query: Dict[str, Any] = Field(default_factory=dict)
    headers: Dict[str, Any] = Field(default_factory=dict)


class TestCaseExpected(BaseModel):
    status: int
    bodyContains: Optional[List[str]] = None


class TestCaseDefinition(BaseModel):
    model_config = ConfigDict(extra="ignore")

    testId: str
    endpoint: str
    method: str
    description: str
    input: TestCaseInput
    expected: TestCaseExpected
    type: str = "SEMANTIC"


app = FastAPI(title="AI Semantic Test Generator")


def _normalize_path(path: str) -> str:
    """Match OpenAPI paths like /pets and /pets/{id} despite LLM formatting."""
    p = (path or "").strip()
    if not p:
        return "/"
    # Strip accidental scheme/host prefix
    if "://" in p:
        try:
            p = urlparse(p).path or "/"
        except Exception:
            pass
    if not p.startswith("/"):
        p = "/" + p
    if len(p) > 1 and p.endswith("/"):
        p = p[:-1]
    return p


def _normalize_method(method: str) -> str:
    m = (method or "").strip().upper()
    aliases = {"GET": "GET", "POST": "POST", "PUT": "PUT", "PATCH": "PATCH", "DELETE": "DELETE", "HEAD": "HEAD", "OPTIONS": "OPTIONS"}
    return aliases.get(m, m)


def _strip_markdown_fences(text: str) -> str:
    """Gemini often wraps JSON in ```json ... ``` blocks."""
    t = text.strip()
    if not t.startswith("```"):
        return t
    lines = t.split("\n")
    if lines and lines[0].startswith("```"):
        lines = lines[1:]
    if lines and lines[-1].strip() == "```":
        lines = lines[:-1]
    return "\n".join(lines).strip()


def _extract_first_json_array(text: str) -> Optional[str]:
    start = text.find("[")
    if start < 0:
        return None
    depth = 0
    for i in range(start, len(text)):
        ch = text[i]
        if ch == "[":
            depth += 1
        elif ch == "]":
            depth -= 1
            if depth == 0:
                return text[start : i + 1]
    return None


def _extract_first_json_object(text: str) -> Optional[str]:
    start = text.find("{")
    if start < 0:
        return None
    depth = 0
    for i in range(start, len(text)):
        ch = text[i]
        if ch == "{":
            depth += 1
        elif ch == "}":
            depth -= 1
            if depth == 0:
                return text[start : i + 1]
    return None


def _parse_test_array(raw: Any) -> List[Dict[str, Any]]:
    if raw is None:
        return []
    if isinstance(raw, list):
        return [item for item in raw if isinstance(item, dict)]
    if not isinstance(raw, str):
        return []

    cleaned = _strip_markdown_fences(raw)
    # Remove common LLM preamble lines
    cleaned = re.sub(r"^(Here is|Here\'s|The JSON|Output:)\s*.*?\n", "", cleaned, flags=re.I | re.M)

    data: Any = None
    for candidate in (cleaned, raw):
        try:
            data = json.loads(candidate)
            break
        except Exception:
            extracted = _extract_first_json_array(candidate)
            if extracted:
                try:
                    data = json.loads(extracted)
                    break
                except Exception:
                    pass
            extracted_obj = _extract_first_json_object(candidate)
            if extracted_obj:
                try:
                    data = json.loads(extracted_obj)
                    break
                except Exception:
                    pass
    if data is None:
        return []

    if isinstance(data, dict):
        for key in ("tests", "testCases", "items", "data", "cases", "results"):
            inner = data.get(key)
            if isinstance(inner, list):
                data = inner
                break
        else:
            return []

    if not isinstance(data, list):
        return []
    return [item for item in data if isinstance(item, dict)]


def _to_text(content: Any) -> str:
    if content is None:
        return ""
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        chunks: List[str] = []
        for part in content:
            if isinstance(part, str):
                chunks.append(part)
            elif isinstance(part, dict):
                text = part.get("text")
                if isinstance(text, str):
                    chunks.append(text)
        return "\n".join(chunks)
    return str(content)


def _allowed_pairs(metadata: ApiMetadata) -> Set[Tuple[str, str]]:
    pairs: Set[Tuple[str, str]] = set()
    for endpoint in metadata.endpoints:
        pairs.add((_normalize_path(endpoint.path), _normalize_method(endpoint.method)))
    return pairs


def _pre_filter(items: List[Dict[str, Any]], metadata: ApiMetadata) -> List[Dict[str, Any]]:
    allowed = _allowed_pairs(metadata)
    filtered: List[Dict[str, Any]] = []
    for item in items:
        path = _normalize_path(str(item.get("endpoint", "")))
        method = _normalize_method(str(item.get("method", "")))
        if not path or not method:
            continue
        if (path, method) not in allowed:
            continue
        if "input" not in item or not isinstance(item.get("input"), dict):
            item["input"] = {"body": {}, "query": {}, "headers": {}}
        if "expected" not in item or not isinstance(item.get("expected"), dict):
            item["expected"] = {"status": 400}
        item["type"] = "SEMANTIC"
        filtered.append(item)
    return filtered


def _fuzzy_match_to_allowed(path: str, method: str, metadata: ApiMetadata) -> Optional[Tuple[str, str]]:
    """If model returns a path variant, map to the closest OpenAPI path."""
    path = _normalize_path(path)
    method = _normalize_method(method)
    allowed = _allowed_pairs(metadata)
    if (path, method) in allowed:
        return path, method
    path_lower = path.lower()
    for ep in metadata.endpoints:
        ap = _normalize_path(ep.path)
        am = _normalize_method(ep.method)
        if am != method:
            continue
        if path_lower == ap.lower():
            return ap, am
        if path_lower.endswith(ap.lower()) or ap.lower().endswith(path_lower):
            return ap, am
    return None


def _pre_filter_fuzzy(items: List[Dict[str, Any]], metadata: ApiMetadata) -> List[Dict[str, Any]]:
    """Second pass: try fuzzy path matching when strict filter removed everything."""
    filtered: List[Dict[str, Any]] = []
    for item in items:
        path = _normalize_path(str(item.get("endpoint", "")))
        method = _normalize_method(str(item.get("method", "")))
        if not path or not method:
            continue
        matched = _fuzzy_match_to_allowed(path, method, metadata)
        if not matched:
            continue
        ap, am = matched
        item["endpoint"] = ap
        item["method"] = am
        if "input" not in item or not isinstance(item.get("input"), dict):
            item["input"] = {"body": {}, "query": {}, "headers": {}}
        if "expected" not in item or not isinstance(item.get("expected"), dict):
            item["expected"] = {"status": 400}
        item["type"] = "SEMANTIC"
        filtered.append(item)
    return filtered


def _build_fallback_semantic(metadata: ApiMetadata, max_tests: int) -> List[Dict[str, Any]]:
    """Deterministic SEMANTIC-shaped tests when the model returns nothing usable."""
    out: List[Dict[str, Any]] = []
    for i, ep in enumerate(metadata.endpoints[:max_tests]):
        path = _normalize_path(ep.path)
        method = _normalize_method(ep.method)
        codes = ep.responseCodes or [400, 404, 422]
        bad = next((c for c in codes if c >= 400), 400)
        out.append(
            {
                "testId": f"TC-SEM-FB-{i + 1}",
                "endpoint": path,
                "method": method,
                "description": "Structured fallback semantic test (LLM output was empty or invalid; paths match spec).",
                "input": {"body": {}, "query": {}, "headers": {}},
                "expected": {"status": bad},
                "type": "SEMANTIC",
            }
        )
    return out


def _validate_items_to_models(items: List[Dict[str, Any]], max_tests: int) -> List[TestCaseDefinition]:
    tests: List[TestCaseDefinition] = []
    for item in items[:max_tests]:
        try:
            if isinstance(item.get("expected"), dict):
                st = item["expected"].get("status")
                if isinstance(st, str) and st.strip().isdigit():
                    item["expected"]["status"] = int(st.strip())
                elif isinstance(st, float) and st == int(st):
                    item["expected"]["status"] = int(st)
            if not item.get("testId"):
                item["testId"] = f"TC-SEM-{len(tests) + 1}"
            if not item.get("description"):
                item["description"] = "Semantic test case"
            tests.append(TestCaseDefinition.model_validate(item))
        except Exception:
            continue
    return tests


@app.get("/health")
def health():
    return {"status": "ok"}


def _compute_semantic_budget(num_endpoints: int) -> int:
    """
    Rule-based generation emits roughly 4–10 tests per endpoint; semantic was previously capped at 20
    total, so it was always a small fraction. Scale semantic budget with API size unless overridden.
    """
    if num_endpoints <= 0:
        return 40
    # Target a healthier mix vs typical rule volume (~7/rule endpoint): aim ~10 semantic per endpoint, capped.
    return min(500, max(50, num_endpoints * 10))


@app.post("/semantic-tests", response_model=list[TestCaseDefinition])
def semantic_tests(metadata: ApiMetadata):
    api_key = os.getenv("GEMINI_API_KEY", "") or os.getenv("GOOGLE_API_KEY", "")
    model_name = os.getenv("LLM_MODEL", "gemini-flash-latest")
    n_eps = len(metadata.endpoints)
    max_tests_raw = os.getenv("MAX_LLM_TESTS", "").strip()
    if max_tests_raw:
        max_tests = int(max_tests_raw)
    else:
        max_tests = _compute_semantic_budget(n_eps)
    critique_enabled = os.getenv("LLM_CRITIQUE_ENABLED", "true").lower() == "true"
    critique_rounds = max(1, int(os.getenv("LLM_CRITIQUE_ROUNDS", "1")))
    max_gen_attempts = max(1, int(os.getenv("LLM_GENERATION_ATTEMPTS", "3")))
    use_fallback = os.getenv("SEMANTIC_FALLBACK_ON_EMPTY", "true").lower() == "true"
    temperature = float(os.getenv("LLM_TEMPERATURE", "0.15"))

    if not api_key:
        return []

    llm = ChatGoogleGenerativeAI(
        model=model_name,
        google_api_key=api_key,
        temperature=temperature,
    )

    endpoints_json = json.dumps([e.model_dump() for e in metadata.endpoints], ensure_ascii=False)
    endpoint_lines = "\n".join(
        f"- {_normalize_path(e.path)} {_normalize_method(e.method)}" for e in metadata.endpoints
    )
    per_ep = max(2, min(12, max_tests // max(n_eps, 1)))

    prompts: List[str] = [
        f"""
You are an expert API tester.
Given the following OpenAPI-derived API endpoint metadata, generate edge-case and negative test cases.

Requirements:
- Generate diverse semantic tests (not copies of the same smoke case): validation errors, wrong types, boundary violations, auth/scopes, empty/invalid payloads, pagination/cursor edge cases when relevant.
- If requestMediaType on an endpoint is application/x-www-form-urlencoded, keep body fields as flat form-style keys (still inside input.body as a JSON object of key/value pairs).
- Output ONLY valid JSON (no markdown, no explanation).
- Output must be a JSON array of objects matching this schema:
  {{
    "testId": "TCxxxx",
    "endpoint": "/path",
    "method": "GET|POST|PUT|PATCH|DELETE",
    "description": "string",
    "input": {{ "body": {{}}, "query": {{}}, "headers": {{}} }},
    "expected": {{ "status": 400 }},
    "type": "SEMANTIC"
  }}
- Use EXACT "endpoint" and "method" strings from the metadata only (same spelling and leading slash as listed).
- There are {n_eps} operations in the spec. Aim for about {per_ep} distinct semantic tests per operation on average
  (vary scenarios: validation, auth, headers, query, body, edge values), without duplicating the same scenario.
- Generate at most {max_tests} test cases total (hard cap).

API Metadata endpoints:
{endpoints_json}
""".strip(),
        f"""
Return ONLY a JSON array (no markdown) of test cases for these API operations. Each object must include:
testId, endpoint, method, description, input (body/query/headers objects), expected (status int), type "SEMANTIC".
Use ONLY these path+method pairs — copy them exactly:
{endpoint_lines}
Max {max_tests} tests.
""".strip(),
        f"""
Output a JSON array only. Minimal valid tests. Fields: testId, endpoint, method, description, input, expected, type.
Allowed path+method (copy exactly):
{endpoint_lines}
""".strip(),
    ]

    candidate_tests: List[Dict[str, Any]] = []
    for attempt in range(min(max_gen_attempts, len(prompts))):
        prompt = prompts[attempt]
        try:
            raw_initial = _to_text(llm.invoke(prompt).content)
        except Exception:
            raw_initial = ""
        if not raw_initial:
            continue
        parsed = _parse_test_array(raw_initial)
        candidate_tests = _pre_filter(parsed, metadata)
        if not candidate_tests and parsed:
            candidate_tests = _pre_filter_fuzzy(parsed, metadata)
        if candidate_tests:
            break

    if critique_enabled and candidate_tests:
        for _ in range(critique_rounds):
            critique_prompt = f"""
You are a strict API test quality reviewer.
Review the current generated tests and identify quality gaps.

Rules:
- Do not invent endpoints/methods outside metadata.
- Prefer edge cases and meaningful negative tests.
- Ensure each test has realistic expected.status.
- Eliminate duplicates or near-duplicates.
- Keep total count <= {max_tests}.

Return ONLY JSON object:
{{
  "issues": ["issue 1", "issue 2"],
  "improvementPlan": ["step 1", "step 2"]
}}

API Metadata endpoints:
{endpoints_json}

Current tests:
{json.dumps(candidate_tests, ensure_ascii=False)}
""".strip()
            try:
                critique_raw = _to_text(llm.invoke(critique_prompt).content)
            except Exception:
                critique_raw = ""
            critique_obj: Dict[str, Any] = {}
            if isinstance(critique_raw, str):
                try:
                    critique_obj = json.loads(_strip_markdown_fences(critique_raw))
                except Exception:
                    critique_obj = {}

            refine_prompt = f"""
You are improving generated API tests based on critique feedback.
Return ONLY a JSON array in the required schema.

Requirements:
- Do not invent endpoints/methods outside metadata.
- Keep total count <= {max_tests}.
- Remove duplicates.
- Focus on high-signal edge and negative tests.
- Use EXACT endpoint paths from the metadata.

API Metadata endpoints:
{endpoints_json}

Current tests:
{json.dumps(candidate_tests, ensure_ascii=False)}

Critique feedback:
{json.dumps(critique_obj, ensure_ascii=False)}
""".strip()
            try:
                refined_raw = _to_text(llm.invoke(refine_prompt).content)
            except Exception:
                refined_raw = ""
            refined = _pre_filter(_parse_test_array(refined_raw), metadata)
            if not refined and refined_raw:
                refined = _pre_filter_fuzzy(_parse_test_array(refined_raw), metadata)
            if refined:
                candidate_tests = refined

    if not candidate_tests and use_fallback and metadata.endpoints:
        candidate_tests = _build_fallback_semantic(metadata, max_tests)

    return _validate_items_to_models(candidate_tests, max_tests)
