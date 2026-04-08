package com.saive.testcasegenerator.coverage;

import com.saive.testcasegenerator.model.ApiMetadata;
import com.saive.testcasegenerator.model.CoverageReportDto;
import com.saive.testcasegenerator.model.TestCaseDefinition;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
public class CoverageAnalyzer {

    /**
     * endpointCoverage = tested_endpoints / total_endpoints
     * responseCodeCoverage = tested_response_codes / total_response_codes
     */
    public CoverageReportDto analyze(ApiMetadata metadata, List<TestCaseDefinition> tests) {
        int totalEndpoints = countEndpoints(metadata);
        if (totalEndpoints == 0) {
            return CoverageReportDto.builder()
                    .endpointCoverage(0)
                    .responseCodeCoverage(0)
                    .methodCoverage(0)
                    .totalEndpoints(0)
                    .testedEndpoints(0)
                    .totalDocumentedResponsePairs(0)
                    .testedResponsePairs(0)
                    .totalDocumentedMethods(0)
                    .testedMethods(0)
                    .build();
        }

        Set<String> documentedEndpointKeys = endpointKeys(metadata);
        Set<String> testedEndpointKeys = new HashSet<>();
        for (TestCaseDefinition t : tests) {
            String k = endpointKey(t.getMethod(), t.getEndpoint());
            if (documentedEndpointKeys.contains(k)) {
                testedEndpointKeys.add(k);
            }
        }

        double endpointPct = (100.0 * testedEndpointKeys.size()) / totalEndpoints;

        // Response-code coverage based on unique status codes only.
        Set<Integer> documentedResponseCodes = documentedResponseCodes(metadata);
        Set<Integer> testedResponseCodes = testedResponseCodes(tests);

        double responseCodePct = 0.0;
        if (!documentedResponseCodes.isEmpty()) {
            responseCodePct = (100.0 * testedResponseCodes.size()) / documentedResponseCodes.size();
        }

        // Extra pair-based metrics (kept for additional visibility).
        Set<String> documentedPairs = documentedResponsePairs(metadata);
        Set<String> testPairs = testResponsePairs(tests);
        int pairTotal = documentedPairs.size();
        int pairHit = 0;
        if (pairTotal > 0) {
            for (String p : documentedPairs) {
                if (testPairs.contains(p)) {
                    pairHit++;
                }
            }
        }

        // Method coverage based on distinct HTTP methods in the spec.
        Set<String> documentedMethods = documentedMethods(metadata);
        Set<String> testedMethods = testedMethods(metadata, tests);
        double methodPct = documentedMethods.isEmpty() ? 0.0 : (100.0 * testedMethods.size()) / documentedMethods.size();

        return CoverageReportDto.builder()
                .endpointCoverage(round1(endpointPct))
                .responseCodeCoverage(round1(responseCodePct))
                .methodCoverage(round1(methodPct))
                .totalEndpoints(totalEndpoints)
                .testedEndpoints(testedEndpointKeys.size())
                .totalDocumentedResponsePairs(pairTotal)
                .testedResponsePairs(pairHit)
                .totalDocumentedMethods(documentedMethods.size())
                .testedMethods(testedMethods.size())
                .build();
    }

    private static int countEndpoints(ApiMetadata metadata) {
        if (metadata == null || metadata.getEndpoints() == null) {
            return 0;
        }
        return metadata.getEndpoints().size();
    }

    private static Set<String> endpointKeys(ApiMetadata metadata) {
        Set<String> set = new HashSet<>();
        if (metadata == null || metadata.getEndpoints() == null) {
            return set;
        }
        for (ApiMetadata.Endpoint ep : metadata.getEndpoints()) {
            set.add(endpointKey(ep.getMethod(), ep.getPath()));
        }
        return set;
    }

    private static Set<String> documentedResponsePairs(ApiMetadata metadata) {
        Set<String> pairs = new HashSet<>();
        if (metadata == null || metadata.getEndpoints() == null) {
            return pairs;
        }
        for (ApiMetadata.Endpoint ep : metadata.getEndpoints()) {
            String ek = endpointKey(ep.getMethod(), ep.getPath());
            if (ep.getResponseCodes() == null || ep.getResponseCodes().isEmpty()) {
                continue;
            }
            for (Integer code : ep.getResponseCodes()) {
                if (code != null) {
                    pairs.add(ek + "#" + code);
                }
            }
        }
        return pairs;
    }

    private static Set<Integer> documentedResponseCodes(ApiMetadata metadata) {
        Set<Integer> codes = new HashSet<>();
        if (metadata == null || metadata.getEndpoints() == null) {
            return codes;
        }
        for (ApiMetadata.Endpoint ep : metadata.getEndpoints()) {
            if (ep.getResponseCodes() == null || ep.getResponseCodes().isEmpty()) {
                continue;
            }
            for (Integer code : ep.getResponseCodes()) {
                if (code != null) {
                    codes.add(code);
                }
            }
        }
        return codes;
    }

    private static Set<Integer> testedResponseCodes(List<TestCaseDefinition> tests) {
        Set<Integer> codes = new HashSet<>();
        if (tests == null) return codes;
        for (TestCaseDefinition t : tests) {
            if (t.getExpected() == null) continue;
            codes.add(t.getExpected().getStatus());
        }
        return codes;
    }

    private static Set<String> documentedMethods(ApiMetadata metadata) {
        Set<String> methods = new HashSet<>();
        if (metadata == null || metadata.getEndpoints() == null) {
            return methods;
        }
        for (ApiMetadata.Endpoint ep : metadata.getEndpoints()) {
            if (ep.getMethod() == null) continue;
            methods.add(ep.getMethod().trim().toUpperCase());
        }
        return methods;
    }

    private static Set<String> testedMethods(ApiMetadata metadata, List<TestCaseDefinition> tests) {
        Set<String> methods = new HashSet<>();
        if (tests == null) return methods;
        if (metadata == null) return methods;
        if (metadata.getEndpoints() == null) return methods;

        // Only count a method as tested when the test targets a documented endpoint (method+path).
        Set<String> documentedEndpointKeys = endpointKeys(metadata);
        for (TestCaseDefinition t : tests) {
            String k = endpointKey(t.getMethod(), t.getEndpoint());
            if (!documentedEndpointKeys.contains(k)) continue;
            if (t.getMethod() != null) {
                methods.add(t.getMethod().trim().toUpperCase());
            }
        }
        return methods;
    }

    private static Set<String> testResponsePairs(List<TestCaseDefinition> tests) {
        Set<String> pairs = new HashSet<>();
        if (tests == null) {
            return pairs;
        }
        for (TestCaseDefinition t : tests) {
            if (t.getExpected() == null) {
                continue;
            }
            String ek = endpointKey(t.getMethod(), t.getEndpoint());
            pairs.add(ek + "#" + t.getExpected().getStatus());
        }
        return pairs;
    }

    static String endpointKey(String method, String path) {
        String m = method == null ? "GET" : method.trim().toUpperCase();
        String p = normalizePath(path);
        return m + " " + p;
    }

    private static String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "/";
        }
        String p = path.trim();
        if (!p.startsWith("/")) {
            p = "/" + p;
        }
        return p;
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
