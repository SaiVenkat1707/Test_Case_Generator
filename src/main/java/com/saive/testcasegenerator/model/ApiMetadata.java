package com.saive.testcasegenerator.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ApiMetadata {

    private List<Endpoint> endpoints;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Endpoint {
        private String path;
        private String method;
        private List<String> parameters; // simplified for now
        private Object requestSchema;    // map: required, schema, mediaType
        private List<Integer> responseCodes;
        private boolean authenticationRequired;
        /** OAuth2 / OpenAPI security scope names required by this operation (flattened). */
        private List<String> securityScopes;
        /** Primary request Content-Type from OpenAPI requestBody.content (e.g. form-urlencoded vs json). */
        private String requestMediaType;
    }
}

