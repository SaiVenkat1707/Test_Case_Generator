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
public class ApiSpecification {

    private String specId;
    private String version;
    private String format; // json or yaml

    private List<Endpoint> endpoints;
    private Map<String, Object> schemas;
    private Map<String, Object> constraints;
}

