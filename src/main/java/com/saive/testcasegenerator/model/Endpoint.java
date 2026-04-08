package com.saive.testcasegenerator.model;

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
public class Endpoint {

    private String endpointId;
    private String path;
    private String httpMethod;

    private List<Map<String, Object>> parameters;
    private Map<String, Object> requestSchema;
    private List<Integer> responseCodes;
    private boolean authenticationRequired;
}

