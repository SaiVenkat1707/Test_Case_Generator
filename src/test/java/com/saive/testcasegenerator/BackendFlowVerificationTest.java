package com.saive.testcasegenerator;

import com.saive.testcasegenerator.model.CoverageReportDto;
import com.saive.testcasegenerator.service.TestCaseGeneratorService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class BackendFlowVerificationTest {

    @Autowired
    private TestCaseGeneratorService testCaseGeneratorService;

    @Test
    void verifiesFlow_specNoRequestBody() throws Exception {
        runAndVerify("openapi/spec_no_request_body.json", "spec_no_request_body.json");
    }

    @Test
    void verifiesFlow_specWithRequestBody() throws Exception {
        runAndVerify("openapi/spec_with_request_body.yaml", "spec_with_request_body.yaml");
    }

    @Test
    void verifiesFlow_specWithRefRequestBody() throws Exception {
        runAndVerify("openapi/spec_with_ref_request_body.json", "spec_with_ref_request_body.json");
    }

    private void runAndVerify(String resourcePath, String originalFilename) throws Exception {
        byte[] bytes = readResource(resourcePath);
        String specId = testCaseGeneratorService.storeSpecification(originalFilename, bytes);

        var result = testCaseGeneratorService.generateTests(specId);
        assertNotNull(result);

        // Validate coverage exists
        CoverageReportDto coverage = testCaseGeneratorService.getCoverage(specId);
        assertNotNull(coverage);
        assertTrue(coverage.getTotalEndpoints() >= 0);

        // Validate artifacts + zip exist
        Path artifactsDir = Path.of("storage").resolve("tests").resolve(specId).resolve("artifacts");
        Path zipPath = Path.of("storage").resolve("tests").resolve(specId).resolve("tests.zip");
        Path postmanCollection = artifactsDir.resolve("postman").resolve("collection.json");
        Path junitFile = artifactsDir.resolve("junit").resolve("GeneratedApiTests.java");
        Path specSavedDir = Path.of("storage").resolve("specs").resolve(specId);
        Path specSavedFile = specSavedDir.resolve("openapi" + extensionOf(originalFilename));
        Path coverageJson = Path.of("storage").resolve("coverage").resolve(specId).resolve("coverage_report.json");
        Path coverageHtml = Path.of("storage").resolve("coverage").resolve(specId).resolve("coverage_report.html");

        assertTrue(Files.exists(zipPath), "Missing tests.zip for specId=" + specId);
        assertTrue(Files.exists(postmanCollection), "Missing Postman collection for specId=" + specId);
        assertTrue(Files.exists(junitFile), "Missing JUnit file for specId=" + specId);
        assertTrue(Files.exists(specSavedFile), "Missing stored OpenAPI file for specId=" + specId);
        assertTrue(Files.exists(coverageJson), "Missing coverage JSON for specId=" + specId);
        assertTrue(Files.exists(coverageHtml), "Missing coverage HTML for specId=" + specId);

        // Basic sanity of coverage metrics.
        // We re-load via API DTO so we also validate serialization/deserialization.
        CoverageReportDto reloaded = testCaseGeneratorService.getCoverage(specId);
        assertNotNull(reloaded);
        assertTrue(reloaded.getEndpointCoverage() >= 0);
        assertTrue(reloaded.getResponseCodeCoverage() >= 0);
        assertTrue(reloaded.getMethodCoverage() >= 0);

        // Ensure zip includes at least the Postman artifact.
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            boolean hasPostman = zip.stream().anyMatch(e -> !e.isDirectory() && e.getName().replace("\\", "/").endsWith("postman/collection.json"));
            assertTrue(hasPostman, "tests.zip missing postman/collection.json for specId=" + specId);
        }
    }

    private static String extensionOf(String filename) {
        if (filename == null) return ".yaml";
        String lower = filename.toLowerCase();
        if (lower.endsWith(".json")) return ".json";
        if (lower.endsWith(".yaml")) return ".yaml";
        if (lower.endsWith(".yml")) return ".yml";
        return ".yaml";
    }

    private static byte[] readResource(String resourcePath) throws IOException {
        try (InputStream in = BackendFlowVerificationTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Resource not found: " + resourcePath);
            return in.readAllBytes();
        }
    }
}

