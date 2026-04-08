package com.saive.testcasegenerator.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public class TestCaseDefinition {

    private String testId;
    private String endpoint;
    private String method;
    private String description;

    private Input input;
    private Expected expected;
    private TestType type;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Input {
        private Map<String, Object> body;
        private Map<String, Object> query;
        /** Values may be strings or other JSON types from LLM output */
        private Map<String, Object> headers;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Expected {
        private int status;
        /** Optional: response body must contain these substrings (REST Assured / codegen). */
        private List<String> bodyContains;
    }

    /**
     * POSITIVE / NEGATIVE / EDGE_CASE = deterministic rule engine; SEMANTIC = LLM (ai-service).
     * Legacy JSON {@code "RULE_BASED"} deserializes as {@link #POSITIVE}.
     */
    public enum TestType {
        POSITIVE,
        NEGATIVE,
        EDGE_CASE,
        SEMANTIC;

        @JsonValue
        public String toJson() {
            return name();
        }

        @JsonCreator
        public static TestType fromJson(String raw) {
            if (raw == null || raw.isBlank()) {
                return POSITIVE;
            }
            String v = raw.trim();
            if ("RULE_BASED".equalsIgnoreCase(v)) {
                return POSITIVE;
            }
            for (TestType t : values()) {
                if (t.name().equalsIgnoreCase(v)) {
                    return t;
                }
            }
            return POSITIVE;
        }
    }
}

