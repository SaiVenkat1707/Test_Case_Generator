package com.saive.testcasegenerator.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CoverageReportDto {

    private double endpointCoverage;
    private double responseCodeCoverage;
    /** Coverage of HTTP methods (e.g. GET, POST) present in the spec that are also exercised by tests. */
    private double methodCoverage;
    private int totalEndpoints;
    private int testedEndpoints;
    /** Documented (operation × status) pairs in the OpenAPI spec */
    private int totalDocumentedResponsePairs;
    /** How many of those pairs are targeted by at least one generated test */
    private int testedResponsePairs;
    private int totalDocumentedMethods;
    private int testedMethods;
    /** ISO-8601 when the report was generated (set when persisting) */
    private String generatedTime;
}

