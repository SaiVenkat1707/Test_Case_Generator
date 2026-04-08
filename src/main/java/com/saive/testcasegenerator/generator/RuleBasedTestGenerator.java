package com.saive.testcasegenerator.generator;

import com.saive.testcasegenerator.model.ApiMetadata;
import com.saive.testcasegenerator.model.TestCaseDefinition;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic tests tagged {@link TestCaseDefinition.TestType#POSITIVE}, {@code NEGATIVE}, {@code EDGE_CASE}.
 * (LLM output uses {@link TestCaseDefinition.TestType#SEMANTIC}.)
 */
@Component
public class RuleBasedTestGenerator {

    private static final int MAX_REQUIRED_FIELDS_NEGATIVES = 8;

    public List<TestCaseDefinition> generate(ApiMetadata metadata) {
        List<TestCaseDefinition> tests = new ArrayList<>();
        if (metadata == null || metadata.getEndpoints() == null) {
            return tests;
        }

        int seq = 1;
        for (ApiMetadata.Endpoint ep : metadata.getEndpoints()) {
            String method = ep.getMethod() == null ? "GET" : ep.getMethod().toUpperCase();
            String path = ep.getPath();
            int success = pickSuccessCode(ep.getResponseCodes());

            tests.add(TestCaseDefinition.builder()
                    .testId(nextId(seq++))
                    .endpoint(path)
                    .method(method)
                    .description("[POSITIVE] Valid request: schema-aware values (happy path)")
                    .input(minimalValidInput(ep, true))
                    .expected(expectedForSuccess(success))
                    .type(TestCaseDefinition.TestType.POSITIVE)
                    .build());

            tests.add(TestCaseDefinition.builder()
                    .testId(nextId(seq++))
                    .endpoint(path)
                    .method(pickWrongMethod(method))
                    .description("[NEGATIVE] HTTP method not allowed for this path")
                    .input(minimalValidInput(ep, true))
                    .expected(expectedForClientError(pickAnyCode(ep.getResponseCodes(), 405, 400)))
                    .type(TestCaseDefinition.TestType.NEGATIVE)
                    .build());

            if (ep.isAuthenticationRequired()) {
                int authFail = pickAnyCode(ep.getResponseCodes(), 401, 403, 400);
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[NEGATIVE] Missing Authorization header / credentials")
                        .input(minimalValidInput(ep, false))
                        .expected(expectedForClientError(authFail))
                        .type(TestCaseDefinition.TestType.NEGATIVE)
                        .build());

                Map<String, Object> badTok = new HashMap<>(minimalHeadersWithAuth(ep, true));
                badTok.put("Authorization", "Bearer invalid_token_for_negative_test");
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[NEGATIVE] Invalid Bearer token")
                        .input(TestCaseDefinition.Input.builder()
                                .body(minimalBody(ep))
                                .query(minimalQuery(ep, true))
                                .headers(badTok)
                                .build())
                        .expected(expectedForClientError(pickAnyCode(ep.getResponseCodes(), 401, 403, 400)))
                        .type(TestCaseDefinition.TestType.NEGATIVE)
                        .build());

                Map<String, Object> expired = new HashMap<>(minimalHeadersWithAuth(ep, true));
                expired.put("Authorization",
                        "Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiZXhwIjoxNTAwMDAwMDAwfQ.invalid_signature_expired_scenario");
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[NEGATIVE] Expired or cryptographically invalid JWT")
                        .input(TestCaseDefinition.Input.builder()
                                .body(minimalBody(ep))
                                .query(minimalQuery(ep, true))
                                .headers(expired)
                                .build())
                        .expected(expectedForClientError(pickAnyCode(ep.getResponseCodes(), 401, 403, 400)))
                        .type(TestCaseDefinition.TestType.NEGATIVE)
                        .build());
            }

            if (ep.getSecurityScopes() != null && !ep.getSecurityScopes().isEmpty() && ep.isAuthenticationRequired()) {
                Map<String, Object> scopeHeaders = new HashMap<>(minimalHeadersWithAuth(ep, true));
                scopeHeaders.put("Authorization", "Bearer token_without_required_oauth_scopes");
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[NEGATIVE] Insufficient OAuth scopes (requires: "
                                + String.join(", ", ep.getSecurityScopes()) + ")")
                        .input(TestCaseDefinition.Input.builder()
                                .body(minimalBody(ep))
                                .query(minimalQuery(ep, true))
                                .headers(scopeHeaders)
                                .build())
                        .expected(expectedForClientError(pickAnyCode(ep.getResponseCodes(), 403, 401, 400)))
                        .type(TestCaseDefinition.TestType.NEGATIVE)
                        .build());
            }

            for (ParsedParam qp : listRequiredQueryParams(ep)) {
                Map<String, Object> q = new HashMap<>(minimalQuery(ep, true));
                q.remove(qp.name);
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[NEGATIVE] Missing required query parameter: " + qp.name)
                        .input(TestCaseDefinition.Input.builder()
                                .body(minimalBody(ep))
                                .query(q)
                                .headers(minimalHeadersWithAuth(ep, true))
                                .build())
                        .expected(expectedForClientError(pickAnyCode(ep.getResponseCodes(), 400, 422)))
                        .type(TestCaseDefinition.TestType.NEGATIVE)
                        .build());

                Map<String, Object> qEmpty = new HashMap<>(minimalQuery(ep, true));
                qEmpty.put(qp.name, "");
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[NEGATIVE] Empty string for required query parameter: " + qp.name)
                        .input(TestCaseDefinition.Input.builder()
                                .body(minimalBody(ep))
                                .query(qEmpty)
                                .headers(minimalHeadersWithAuth(ep, true))
                                .build())
                        .expected(expectedForClientError(pickAnyCode(ep.getResponseCodes(), 400, 422)))
                        .type(TestCaseDefinition.TestType.NEGATIVE)
                        .build());
            }

            int badRequest = pickAnyCode(ep.getResponseCodes(), 400, 422);
            Map<String, Object> queryInvalid = new HashMap<>(minimalQuery(ep, true));
            queryInvalid.put("invalid_param_tc", "%%%not_a_valid_value%%%");
            tests.add(TestCaseDefinition.builder()
                    .testId(nextId(seq++))
                    .endpoint(path)
                    .method(method)
                    .description("[NEGATIVE] Unexpected query parameter (validation)")
                    .input(TestCaseDefinition.Input.builder()
                            .body(minimalBody(ep))
                            .query(queryInvalid)
                            .headers(minimalHeadersWithAuth(ep, true))
                            .build())
                    .expected(expectedForClientError(badRequest))
                    .type(TestCaseDefinition.TestType.NEGATIVE)
                    .build());

            if (method.equals("POST") || method.equals("PUT") || method.equals("PATCH")) {
                int emptyBodyFail = pickAnyCode(ep.getResponseCodes(), 400, 415, 422);
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[NEGATIVE] Empty JSON body when a schema is expected")
                        .input(TestCaseDefinition.Input.builder()
                                .body(Map.of())
                                .query(minimalQuery(ep, true))
                                .headers(minimalHeadersWithAuth(ep, true))
                                .build())
                        .expected(expectedForClientError(emptyBodyFail))
                        .type(TestCaseDefinition.TestType.NEGATIVE)
                        .build());

                seq = addSchemaDrivenCases(tests, seq, ep, path, method, success);
            }
        }

        return tests;
    }

    private TestCaseDefinition.Expected expectedForSuccess(int status) {
        return TestCaseDefinition.Expected.builder().status(status).build();
    }

    private TestCaseDefinition.Expected expectedForClientError(int status) {
        List<String> hints = ExpectedResponseHints.forClientErrorStatus(status);
        if (hints == null) {
            return TestCaseDefinition.Expected.builder().status(status).build();
        }
        return TestCaseDefinition.Expected.builder().status(status).bodyContains(hints).build();
    }

    /**
     * Per-field negatives (missing, wrong type, empty, invalid email), edge (exact min/max), positive interior.
     */
    private int addSchemaDrivenCases(
            List<TestCaseDefinition> tests,
            int seq,
            ApiMetadata.Endpoint ep,
            String path,
            String method,
            int successCode
    ) {
        Object requestSchemaWrapper = ep.getRequestSchema();
        if (!(requestSchemaWrapper instanceof Map<?, ?> wrapper)) {
            return seq;
        }
        Object schemaObj = wrapper.get("schema");
        if (!(schemaObj instanceof Map<?, ?> schemaMap)) {
            return seq;
        }
        if (!"object".equalsIgnoreCase(String.valueOf(schemaMap.get("type")))) {
            return seq;
        }
        Object propertiesObj = schemaMap.get("properties");
        if (!(propertiesObj instanceof Map<?, ?> properties)) {
            return seq;
        }

        List<String> requiredFields = extractRequiredFields(schemaMap.get("required"));
        if (requiredFields.isEmpty()) {
            return seq;
        }

        int limit = Math.min(requiredFields.size(), MAX_REQUIRED_FIELDS_NEGATIVES);
        int badRequest = pickAnyCode(ep.getResponseCodes(), 400, 422);

        for (int fi = 0; fi < limit; fi++) {
            String field = requiredFields.get(fi);
            Object fieldSchemaObj = properties.get(field);
            if (!(fieldSchemaObj instanceof Map<?, ?> fieldSchema)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> fs = (Map<String, Object>) fieldSchema;

            List<String> reqOne = List.of(field);
            Map<String, Object> baseValid = buildBodyFromProperties(properties, requiredFields);

            // Missing this required field
            Map<String, Object> missing = new HashMap<>(baseValid);
            missing.remove(field);
            tests.add(TestCaseDefinition.builder()
                    .testId(nextId(seq++))
                    .endpoint(path)
                    .method(method)
                    .description("[NEGATIVE] Missing required body field: " + field)
                    .input(TestCaseDefinition.Input.builder()
                            .body(missing)
                            .query(minimalQuery(ep, true))
                            .headers(minimalHeadersWithAuth(ep, true))
                            .build())
                    .expected(expectedForClientError(badRequest))
                    .type(TestCaseDefinition.TestType.NEGATIVE)
                    .build());

            // Wrong JSON type
            Object wrong = wrongValueForFieldType(fieldSchema.get("type"));
            Map<String, Object> wrongTypeBody = new HashMap<>(baseValid);
            wrongTypeBody.put(field, wrong);
            tests.add(TestCaseDefinition.builder()
                    .testId(nextId(seq++))
                    .endpoint(path)
                    .method(method)
                    .description("[NEGATIVE] Wrong JSON type for field: " + field)
                    .input(TestCaseDefinition.Input.builder()
                            .body(wrongTypeBody)
                            .query(minimalQuery(ep, true))
                            .headers(minimalHeadersWithAuth(ep, true))
                            .build())
                    .expected(expectedForClientError(badRequest))
                    .type(TestCaseDefinition.TestType.NEGATIVE)
                    .build());

            String fmt = fs.get("format") == null ? null : String.valueOf(fs.get("format")).toLowerCase();
            boolean emailLike = "email".equals(fmt) || (field != null && field.toLowerCase().contains("email"));
            if (emailLike) {
                Map<String, Object> badEmail = new HashMap<>(baseValid);
                badEmail.put(field, SampleValueGenerator.invalidEmailSample());
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[NEGATIVE] Invalid email format for field: " + field)
                        .input(TestCaseDefinition.Input.builder()
                                .body(badEmail)
                                .query(minimalQuery(ep, true))
                                .headers(minimalHeadersWithAuth(ep, true))
                                .build())
                        .expected(expectedForClientError(badRequest))
                        .type(TestCaseDefinition.TestType.NEGATIVE)
                        .build());
            }
            if ("string".equalsIgnoreCase(String.valueOf(fieldSchema.get("type")))) {
                Map<String, Object> emptyStr = new HashMap<>(baseValid);
                emptyStr.put(field, SampleValueGenerator.emptyStringSample());
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[NEGATIVE] Empty string for required string field: " + field)
                        .input(TestCaseDefinition.Input.builder()
                                .body(emptyStr)
                                .query(minimalQuery(ep, true))
                                .headers(minimalHeadersWithAuth(ep, true))
                                .build())
                        .expected(expectedForClientError(badRequest))
                        .type(TestCaseDefinition.TestType.NEGATIVE)
                        .build());
            }

            Object outside = outsideBoundaryValue(fieldSchema);
            if (outside != null) {
                Map<String, Object> outBody = new HashMap<>(baseValid);
                outBody.put(field, outside);
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[NEGATIVE] Value outside min/max or maxLength for field: " + field)
                        .input(TestCaseDefinition.Input.builder()
                                .body(outBody)
                                .query(minimalQuery(ep, true))
                                .headers(minimalHeadersWithAuth(ep, true))
                                .build())
                        .expected(expectedForClientError(badRequest))
                        .type(TestCaseDefinition.TestType.NEGATIVE)
                        .build());
            }

            Object inside = insideConstraintValue(fieldSchema);
            if (inside != null) {
                Map<String, Object> inBody = new HashMap<>(baseValid);
                inBody.put(field, inside);
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[POSITIVE] Value strictly inside documented constraints: " + field)
                        .input(TestCaseDefinition.Input.builder()
                                .body(inBody)
                                .query(minimalQuery(ep, true))
                                .headers(minimalHeadersWithAuth(ep, true))
                                .build())
                        .expected(expectedForSuccess(successCode))
                        .type(TestCaseDefinition.TestType.POSITIVE)
                        .build());
            }

            // Edge: exactly at min / max numeric, or exact minLength / maxLength string
            Object edgeExact = exactBoundaryValid(fieldSchema);
            if (edgeExact != null) {
                Map<String, Object> edgeBody = new HashMap<>(baseValid);
                edgeBody.put(field, edgeExact);
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[EDGE_CASE] Value exactly at min/max boundary (valid): " + field)
                        .input(TestCaseDefinition.Input.builder()
                                .body(edgeBody)
                                .query(minimalQuery(ep, true))
                                .headers(minimalHeadersWithAuth(ep, true))
                                .build())
                        .expected(expectedForSuccess(successCode))
                        .type(TestCaseDefinition.TestType.EDGE_CASE)
                        .build());
            }

            // Channel / id style: explicit empty id variant once per first matching field
            if (fi == 0 && field.toLowerCase().contains("channel")) {
                Map<String, Object> emptyId = new HashMap<>(baseValid);
                emptyId.put(field, "");
                tests.add(TestCaseDefinition.builder()
                        .testId(nextId(seq++))
                        .endpoint(path)
                        .method(method)
                        .description("[NEGATIVE] Empty channel_id / identifier")
                        .input(TestCaseDefinition.Input.builder()
                                .body(emptyId)
                                .query(minimalQuery(ep, true))
                                .headers(minimalHeadersWithAuth(ep, true))
                                .build())
                        .expected(expectedForClientError(badRequest))
                        .type(TestCaseDefinition.TestType.NEGATIVE)
                        .build());
            }
        }

        return seq;
    }

    private Object exactBoundaryValid(Map<?, ?> fieldSchema) {
        String t = fieldSchema.get("type") == null ? null : String.valueOf(fieldSchema.get("type")).toLowerCase();
        if ("integer".equals(t) || "number".equals(t)) {
            Number min = toNumber(fieldSchema.get("minimum"));
            Number max = toNumber(fieldSchema.get("maximum"));
            if (min != null) {
                return "integer".equals(t) ? min.intValue() : min.doubleValue();
            }
            if (max != null) {
                return "integer".equals(t) ? max.intValue() : max.doubleValue();
            }
        }
        if ("string".equals(t)) {
            Integer minL = toInt(fieldSchema.get("minLength"));
            Integer maxL = toInt(fieldSchema.get("maxLength"));
            if (minL != null && minL > 0) {
                return "x".repeat(minL);
            }
            if (maxL != null && maxL > 0) {
                return "x".repeat(maxL);
            }
        }
        return null;
    }

    private TestCaseDefinition.Input minimalValidInput(ApiMetadata.Endpoint ep, boolean includeAuth) {
        return TestCaseDefinition.Input.builder()
                .body(minimalBody(ep))
                .query(minimalQuery(ep, true))
                .headers(minimalHeadersWithAuth(ep, includeAuth))
                .build();
    }

    private Map<String, Object> minimalBody(ApiMetadata.Endpoint ep) {
        Object requestSchemaWrapper = ep.getRequestSchema();
        if (!(requestSchemaWrapper instanceof Map<?, ?> wrapper)) {
            return new HashMap<>();
        }
        Object schemaObj = wrapper.get("schema");
        if (!(schemaObj instanceof Map<?, ?> schemaMap)) {
            return new HashMap<>();
        }
        if (!"object".equalsIgnoreCase(String.valueOf(schemaMap.get("type")))) {
            return new HashMap<>();
        }
        Object propertiesObj = schemaMap.get("properties");
        if (!(propertiesObj instanceof Map<?, ?> properties)) {
            return new HashMap<>();
        }
        List<String> requiredFields = extractRequiredFields(schemaMap.get("required"));
        if (requiredFields.isEmpty()) {
            for (Object k : properties.keySet()) {
                if (k instanceof String s && !s.isBlank()) {
                    requiredFields = List.of(s);
                    break;
                }
            }
        }
        return buildBodyFromProperties(properties, requiredFields);
    }

    private Map<String, Object> minimalQuery(ApiMetadata.Endpoint ep, boolean onlyRequired) {
        Map<String, Object> query = new HashMap<>();
        if (ep.getParameters() == null) {
            return query;
        }
        for (String raw : ep.getParameters()) {
            ParsedParam pp = ParsedParam.parse(raw);
            if (pp == null) continue;
            if (!"query".equalsIgnoreCase(pp.in)) continue;
            if (onlyRequired && !pp.required) continue;
            if (pp.name == null || pp.name.isBlank()) continue;
            query.put(pp.name, placeholderValueForParamType(pp.type, pp.name));
        }
        return query;
    }

    private List<ParsedParam> listRequiredQueryParams(ApiMetadata.Endpoint ep) {
        List<ParsedParam> out = new ArrayList<>();
        if (ep.getParameters() == null) {
            return out;
        }
        for (String raw : ep.getParameters()) {
            ParsedParam pp = ParsedParam.parse(raw);
            if (pp == null) continue;
            if ("query".equalsIgnoreCase(pp.in) && pp.required) {
                out.add(pp);
            }
        }
        return out;
    }

    private Map<String, Object> minimalHeadersWithAuth(ApiMetadata.Endpoint ep, boolean includeAuth) {
        Map<String, Object> headers = new HashMap<>();
        headers.put("Accept", "application/json");
        if (hasWritableBody(ep)) {
            headers.put("Content-Type", effectiveMediaType(ep));
        }
        if (includeAuth && ep != null && ep.isAuthenticationRequired()) {
            headers.put("Authorization", "Bearer <token>");
        }
        if (ep != null && ep.getParameters() != null) {
            for (String raw : ep.getParameters()) {
                ParsedParam pp = ParsedParam.parse(raw);
                if (pp == null) continue;
                if (!"header".equalsIgnoreCase(pp.in)) continue;
                if (pp.name == null || pp.name.isBlank()) continue;
                if ("Authorization".equalsIgnoreCase(pp.name)) continue;
                headers.put(pp.name, placeholderValueForParamType(pp.type, pp.name));
            }
        }
        return headers;
    }

    private boolean hasWritableBody(ApiMetadata.Endpoint ep) {
        if (ep == null || ep.getMethod() == null) return false;
        String m = ep.getMethod().toUpperCase();
        if (!m.equals("POST") && !m.equals("PUT") && !m.equals("PATCH")) {
            return false;
        }
        return ep.getRequestSchema() != null;
    }

    private String effectiveMediaType(ApiMetadata.Endpoint ep) {
        if (ep.getRequestMediaType() != null && !ep.getRequestMediaType().isBlank()) {
            return ep.getRequestMediaType();
        }
        Object wrapper = ep.getRequestSchema();
        if (wrapper instanceof Map<?, ?> m && m.get("mediaType") != null) {
            return String.valueOf(m.get("mediaType"));
        }
        return "application/json";
    }

    private String pickWrongMethod(String method) {
        if ("GET".equalsIgnoreCase(method)) return "POST";
        if ("POST".equalsIgnoreCase(method)) return "GET";
        if ("PUT".equalsIgnoreCase(method)) return "GET";
        if ("PATCH".equalsIgnoreCase(method)) return "GET";
        if ("DELETE".equalsIgnoreCase(method)) return "POST";
        return "GET";
    }

    private int pickSuccessCode(List<Integer> responseCodes) {
        if (responseCodes != null) {
            for (Integer c : responseCodes) {
                if (c != null && c >= 200 && c < 300) {
                    return c;
                }
            }
        }
        return 200;
    }

    private int pickAnyCode(List<Integer> responseCodes, int... preferred) {
        if (responseCodes != null) {
            for (int p : preferred) {
                for (Integer c : responseCodes) {
                    if (c != null && c == p) {
                        return p;
                    }
                }
            }
        }
        return preferred.length > 0 ? preferred[0] : 400;
    }

    private List<String> extractRequiredFields(Object requiredObj) {
        if (requiredObj instanceof List<?> list) {
            List<String> required = new ArrayList<>();
            for (Object o : list) {
                if (o instanceof String s && !s.isBlank()) {
                    required.add(s);
                }
            }
            return required;
        }
        return List.of();
    }

    private Map<String, Object> buildBodyFromProperties(Map<?, ?> properties, List<String> fields) {
        Map<String, Object> body = new HashMap<>();
        if (fields == null || fields.isEmpty()) {
            return body;
        }
        for (String f : fields) {
            Object fieldSchemaObj = properties.get(f);
            if (!(fieldSchemaObj instanceof Map<?, ?> fieldSchema)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> fs = (Map<String, Object>) fieldSchema;
            body.put(f, SampleValueGenerator.validSample(f, fs));
        }
        return body;
    }

    private Object placeholderValueForParamType(String type, String name) {
        if (type == null) return SampleValueGenerator.validSample(name, Map.of("type", "string"));
        String t = type.toLowerCase();
        return switch (t) {
            case "integer" -> 1;
            case "number" -> 1.0;
            case "boolean" -> true;
            default -> SampleValueGenerator.validSample(name, Map.of("type", "string"));
        };
    }

    private Object wrongValueForFieldType(Object typeObj) {
        String type = typeObj == null ? "any" : String.valueOf(typeObj).toLowerCase();
        return switch (type) {
            case "integer", "number" -> "not-a-number";
            case "boolean" -> "not-a-boolean";
            case "string" -> 12345;
            case "array" -> "should-be-array-not-string";
            default -> "%%%invalid%%";
        };
    }

    private Object outsideBoundaryValue(Map<?, ?> fieldSchema) {
        String t = fieldSchema.get("type") == null ? null : String.valueOf(fieldSchema.get("type")).toLowerCase();
        if ("integer".equals(t) || "number".equals(t)) {
            Number min = toNumber(fieldSchema.get("minimum"));
            if (min != null) {
                return "integer".equals(t) ? min.intValue() - 1 : min.doubleValue() - 1.0;
            }
            Number max = toNumber(fieldSchema.get("maximum"));
            if (max != null) {
                return "integer".equals(t) ? max.intValue() + 1 : max.doubleValue() + 1.0;
            }
        }
        if ("string".equals(t)) {
            Integer minLength = toInt(fieldSchema.get("minLength"));
            Integer maxLength = toInt(fieldSchema.get("maxLength"));
            if (minLength != null && minLength > 0) {
                return "";
            }
            if (maxLength != null) {
                return "a".repeat(Math.max(0, maxLength + 1));
            }
        }
        return null;
    }

    private Object insideConstraintValue(Map<?, ?> fieldSchema) {
        String t = fieldSchema.get("type") == null ? null : String.valueOf(fieldSchema.get("type")).toLowerCase();
        if ("integer".equals(t) || "number".equals(t)) {
            Number min = toNumber(fieldSchema.get("minimum"));
            Number max = toNumber(fieldSchema.get("maximum"));
            if (min != null && max != null) {
                double mid = (min.doubleValue() + max.doubleValue()) / 2.0;
                if ("integer".equals(t)) {
                    return (int) Math.round(mid);
                }
                return mid;
            }
        }
        if ("string".equals(t)) {
            Integer minLength = toInt(fieldSchema.get("minLength"));
            Integer maxLength = toInt(fieldSchema.get("maxLength"));
            if (minLength != null && maxLength != null && maxLength > minLength) {
                int target = minLength + (maxLength - minLength) / 2;
                return "x".repeat(Math.max(minLength, Math.min(target, maxLength)));
            }
            if (minLength != null && minLength > 0) {
                return "x".repeat(minLength + 2);
            }
        }
        return null;
    }

    private Number toNumber(Object v) {
        if (v instanceof Number n) return n;
        if (v instanceof String s) {
            try {
                return Double.parseDouble(s);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private Integer toInt(Object v) {
        if (v instanceof Integer i) return i;
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s) {
            try {
                return Integer.parseInt(s);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private String nextId(int seq) {
        return String.format("TC%04d", seq);
    }

    private static class ParsedParam {
        final String name;
        final String in;
        final boolean required;
        final String type;

        private ParsedParam(String name, String in, boolean required, String type) {
            this.name = name;
            this.in = in;
            this.required = required;
            this.type = type;
        }

        static ParsedParam parse(String raw) {
            if (raw == null || raw.isBlank()) return null;
            try {
                String[] parts = raw.split("\\|");
                String[] nameIn = parts[0].split("@", 2);
                String name = nameIn[0];
                String in = nameIn.length > 1 ? nameIn[1] : "";
                boolean required = false;
                String type = "any";
                for (int i = 1; i < parts.length; i++) {
                    String[] kv = parts[i].split("=", 2);
                    if (kv.length != 2) continue;
                    if ("required".equalsIgnoreCase(kv[0])) {
                        required = Boolean.parseBoolean(kv[1]);
                    }
                    if ("type".equalsIgnoreCase(kv[0])) {
                        type = kv[1];
                    }
                }
                return new ParsedParam(name, in, required, type);
            } catch (Exception ignored) {
                return null;
            }
        }
    }
}
