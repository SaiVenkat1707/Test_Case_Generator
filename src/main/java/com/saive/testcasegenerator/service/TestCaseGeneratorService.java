package com.saive.testcasegenerator.service;

import com.saive.testcasegenerator.model.CoverageReportDto;

import java.nio.file.Path;
import java.util.Map;

public interface TestCaseGeneratorService {

    /**
     * Store the uploaded spec file and return a generated specId.
     */
    String storeSpecification(String originalFilename, byte[] content);

    /**
     * Trigger parsing, rule-based + semantic generation, validation, artifact creation, and coverage.
     * Returns a simple summary for now.
     */
    Map<String, Object> generateTests(String specId);

    /**
     * Get coverage report for a spec.
     */
    CoverageReportDto getCoverage(String specId);

    /**
     * Get path to generated tests ZIP, if available.
     */
    Path getGeneratedTestsZip(String specId);

    /**
     * Get path to generated coverage HTML report, if available.
     */
    Path getCoverageHtml(String specId);
}

