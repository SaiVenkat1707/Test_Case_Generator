package com.saive.testcasegenerator.validation;

import com.saive.testcasegenerator.model.ApiMetadata;
import com.saive.testcasegenerator.model.TestCaseDefinition;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class Validator {

    /**
     * Phase 6 validation:
     * - Ensure structural fields are present (non-null).
     * - Remove tests that target endpoints/methods not present in metadata.
     * - Optionally prune tests whose expected status isn't documented for that endpoint.
     *
     * This is intentionally conservative: it won’t fail the whole pipeline if some tests are invalid.
     */
    public List<TestCaseDefinition> validateAndPrune(ApiMetadata metadata, List<TestCaseDefinition> tests) {
        List<TestCaseDefinition> out = new ArrayList<>();
        if (tests == null || tests.isEmpty()) {
            return out;
        }

        for (TestCaseDefinition t : tests) {
            if (t == null) {
                continue;
            }

            // Fill missing structure
            normalize(t);

            if (metadata == null || metadata.getEndpoints() == null || metadata.getEndpoints().isEmpty()) {
                out.add(t);
                continue;
            }

            if (!targetsKnownEndpoint(metadata, t)) {
                continue;
            }

            // SEMANTIC: allow undocumented statuses (specs omit 4xx/5xx).
            // NEGATIVE: keep failure scenarios even when the spec only documents 2xx (very common).
            // POSITIVE / EDGE_CASE: expected status must appear under that operation's responses.
            TestCaseDefinition.TestType ty = t.getType();
            boolean skipDocCheck = ty == TestCaseDefinition.TestType.SEMANTIC
                    || ty == TestCaseDefinition.TestType.NEGATIVE;
            if (!skipDocCheck && !expectedStatusDocumented(metadata, t)) {
                continue;
            }

            out.add(t);
        }

        return out;
    }

    private void normalize(TestCaseDefinition t) {
        if (t.getTestId() == null || t.getTestId().isBlank()) {
            t.setTestId("TC_UNKNOWN");
        }
        if (t.getEndpoint() == null) {
            t.setEndpoint("");
        }
        if (t.getMethod() == null || t.getMethod().isBlank()) {
            t.setMethod("GET");
        }
        if (t.getDescription() == null) {
            t.setDescription("");
        }

        if (t.getInput() == null) {
            t.setInput(TestCaseDefinition.Input.builder()
                    .body(new HashMap<>())
                    .query(new HashMap<>())
                    .headers(new HashMap<>())
                    .build());
            return;
        }
        if (t.getInput().getBody() == null) t.getInput().setBody(new HashMap<>());
        if (t.getInput().getQuery() == null) t.getInput().setQuery(new HashMap<>());
        if (t.getInput().getHeaders() == null) t.getInput().setHeaders(new HashMap<>());

        if (t.getExpected() == null) {
            t.setExpected(TestCaseDefinition.Expected.builder().status(400).build());
            return;
        }
        // status is int primitive; if it's wrong we prune later.
    }

    /**
     * Match path + method when possible. For {@link TestCaseDefinition.TestType#NEGATIVE} tests that use a
     * different HTTP method on purpose (wrong-method cases), the method on the test will not equal the
     * operation's method — still accept if the path exists on the spec.
     */
    private boolean targetsKnownEndpoint(ApiMetadata metadata, TestCaseDefinition t) {
        if (metadata.getEndpoints() == null) return true;
        String method = t.getMethod() == null ? "" : t.getMethod().trim().toUpperCase();
        String path = normalizePath(t.getEndpoint());
        boolean pathSeen = false;
        boolean exactMatch = false;
        for (ApiMetadata.Endpoint ep : metadata.getEndpoints()) {
            String epMethod = ep.getMethod() == null ? "" : ep.getMethod().trim().toUpperCase();
            String epPath = normalizePath(ep.getPath());
            if (!path.equals(epPath)) {
                continue;
            }
            pathSeen = true;
            if (method.equals(epMethod)) {
                exactMatch = true;
                break;
            }
        }
        if (exactMatch) {
            return true;
        }
        return pathSeen && t.getType() == TestCaseDefinition.TestType.NEGATIVE;
    }

    private boolean expectedStatusDocumented(ApiMetadata metadata, TestCaseDefinition t) {
        if (metadata.getEndpoints() == null) return true;

        String method = t.getMethod() == null ? "" : t.getMethod().trim().toUpperCase();
        String path = normalizePath(t.getEndpoint());
        int expectedStatus = t.getExpected() != null ? t.getExpected().getStatus() : -1;

        // Find matching endpoint in metadata and check status is documented.
        for (ApiMetadata.Endpoint ep : metadata.getEndpoints()) {
            String epMethod = ep.getMethod() == null ? "" : ep.getMethod().trim().toUpperCase();
            String epPath = normalizePath(ep.getPath());
            if (!method.equals(epMethod) || !path.equals(epPath)) continue;

            if (ep.getResponseCodes() == null || ep.getResponseCodes().isEmpty()) {
                return true; // nothing documented; don’t prune
            }

            return ep.getResponseCodes().contains(expectedStatus);
        }

        return true;
    }

    private static String normalizePath(String path) {
        if (path == null) return "/";
        String p = path.trim();
        if (p.isEmpty()) return "/";
        if (!p.startsWith("/")) return "/" + p;
        return p;
    }
}

