package com.saive.testcasegenerator.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.saive.testcasegenerator.artifact.ArtifactGenerator;
import com.saive.testcasegenerator.coverage.CoverageAnalyzer;
import com.saive.testcasegenerator.validation.Validator;
import com.saive.testcasegenerator.model.ApiMetadata;
import com.saive.testcasegenerator.model.CoverageReportDto;
import com.saive.testcasegenerator.model.TestCaseDefinition;
import com.saive.testcasegenerator.ai.AiServiceClient;
import com.saive.testcasegenerator.generator.RuleBasedTestGenerator;
import com.saive.testcasegenerator.parser.OpenApiParser;
import com.saive.testcasegenerator.service.TestCaseGeneratorService;
import com.saive.testcasegenerator.util.DirectoryZipper;
import com.saive.testcasegenerator.validation.TestCaseDeduplicator;
import com.saive.testcasegenerator.api.exceptions.ArtifactsNotFoundException;
import com.saive.testcasegenerator.api.exceptions.CoverageNotFoundException;
import com.saive.testcasegenerator.api.exceptions.SpecNotFoundException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Main pipeline: parse → rule tests → Python semantic tests → merge → artifacts → coverage.
 */
@Service
public class TestCaseGeneratorServiceImpl implements TestCaseGeneratorService {

    private final Path storageRoot = Paths.get("storage");
    private final Path specsDir = storageRoot.resolve("specs");
    private final Path testsDir = storageRoot.resolve("tests");
    private final Path coverageDir = storageRoot.resolve("coverage");

    private final OpenApiParser openApiParser;
    private final RuleBasedTestGenerator ruleBasedTestGenerator;
    private final AiServiceClient aiServiceClient;
    private final TestCaseDeduplicator testCaseDeduplicator;
    private final CoverageAnalyzer coverageAnalyzer;
    private final ArtifactGenerator artifactGenerator;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    public TestCaseGeneratorServiceImpl(
            OpenApiParser openApiParser,
            RuleBasedTestGenerator ruleBasedTestGenerator,
            AiServiceClient aiServiceClient,
            TestCaseDeduplicator testCaseDeduplicator,
            CoverageAnalyzer coverageAnalyzer,
            ArtifactGenerator artifactGenerator,
            ObjectMapper objectMapper,
            Validator validator
    ) {
        this.openApiParser = openApiParser;
        this.ruleBasedTestGenerator = ruleBasedTestGenerator;
        this.aiServiceClient = aiServiceClient;
        this.testCaseDeduplicator = testCaseDeduplicator;
        this.coverageAnalyzer = coverageAnalyzer;
        this.artifactGenerator = artifactGenerator;
        this.objectMapper = objectMapper.copy().enable(SerializationFeature.INDENT_OUTPUT);
        this.validator = validator;
        try {
            Files.createDirectories(specsDir);
            Files.createDirectories(testsDir);
            Files.createDirectories(coverageDir);
        } catch (Exception e) {
            throw new RuntimeException("Failed to create storage directories", e);
        }
    }

    @Override
    public String storeSpecification(String originalFilename, byte[] content) {
        String specId = UUID.randomUUID().toString();
        String ext = extensionOf(originalFilename);
        Path specFolder = specsDir.resolve(specId);
        Path dest = specFolder.resolve("openapi" + ext);
        try {
            Files.createDirectories(specFolder);
            Files.write(dest, content);
        } catch (Exception e) {
            throw new RuntimeException("Failed to store specification", e);
        }
        return specId;
    }

    @Override
    public Map<String, Object> generateTests(String specId) {
        Path specPath = findSpecPath(specId);
        if (specPath == null) {
            throw new SpecNotFoundException("Specification not found for specId=" + specId);
        }

        ApiMetadata metadata = openApiParser.parse(specPath);
        int endpointCount = metadata.getEndpoints() != null ? metadata.getEndpoints().size() : 0;

        List<TestCaseDefinition> ruleBased = ruleBasedTestGenerator.generate(metadata);
        AiServiceClient.SemanticGenerationResult semanticResult = aiServiceClient.generateSemanticTestsWithStatus(metadata);
        List<TestCaseDefinition> semantic = semanticResult.tests();

        List<TestCaseDefinition> all = new ArrayList<>(ruleBased.size() + semantic.size());
        all.addAll(ruleBased);
        all.addAll(semantic);
        all = testCaseDeduplicator.dedupe(all);
        all = validator.validateAndPrune(metadata, all);

        CoverageReportDto coverage = coverageAnalyzer.analyze(metadata, all);
        String generatedAt = OffsetDateTime.now(ZoneOffset.UTC).toString();
        CoverageReportDto reportToStore = CoverageReportDto.builder()
                .endpointCoverage(coverage.getEndpointCoverage())
                .responseCodeCoverage(coverage.getResponseCodeCoverage())
                .methodCoverage(coverage.getMethodCoverage())
                .totalEndpoints(coverage.getTotalEndpoints())
                .testedEndpoints(coverage.getTestedEndpoints())
                .totalDocumentedResponsePairs(coverage.getTotalDocumentedResponsePairs())
                .testedResponsePairs(coverage.getTestedResponsePairs())
                .totalDocumentedMethods(coverage.getTotalDocumentedMethods())
                .testedMethods(coverage.getTestedMethods())
                .generatedTime(generatedAt)
                .build();

        Path testSpecDir = testsDir.resolve(specId);
        Path artifactDir = testSpecDir.resolve("artifacts");
        try {
            Files.createDirectories(testSpecDir);
            Files.deleteIfExists(testSpecDir.resolve("tests.zip"));
            if (Files.exists(artifactDir)) {
                try (Stream<Path> walk = Files.walk(artifactDir)) {
                    walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (IOException ignored) {
                        }
                    });
                }
            }
            artifactGenerator.writeAll(artifactDir, all);
            Path zipPath = testSpecDir.resolve("tests.zip");
            DirectoryZipper.zipDirectory(artifactDir, zipPath);
        } catch (IOException e) {
            throw new RuntimeException("Artifact generation failed: " + e.getMessage(), e);
        }

        Path coverageSpecDir = coverageDir.resolve(specId);
        try {
            Files.createDirectories(coverageSpecDir);
            objectMapper.writeValue(coverageSpecDir.resolve("coverage_report.json").toFile(), reportToStore);
            Files.writeString(
                    coverageSpecDir.resolve("coverage_report.html"),
                    buildCoverageHtml(reportToStore),
                    StandardCharsets.UTF_8
            );
        } catch (IOException e) {
            throw new RuntimeException("Coverage report write failed: " + e.getMessage(), e);
        }

        return Map.of(
                "specId", specId,
                "endpointCount", endpointCount,
                "ruleBasedTestCount", ruleBased.size(),
                "semanticTestCount", semantic.size(),
                "aiServiceStatus", semanticResult.status(),
                "aiServiceMessage", semanticResult.message() == null ? "" : semanticResult.message(),
                "testCount", all.size(),
                "coverage", Map.of(
                        "endpointCoverage", reportToStore.getEndpointCoverage(),
                        "responseCodeCoverage", reportToStore.getResponseCodeCoverage(),
                        "totalEndpoints", reportToStore.getTotalEndpoints(),
                        "testedEndpoints", reportToStore.getTestedEndpoints(),
                        "totalDocumentedResponsePairs", reportToStore.getTotalDocumentedResponsePairs(),
                        "testedResponsePairs", reportToStore.getTestedResponsePairs()
                ),
                "testsPreview", all.stream().limit(10).toList(),
                "artifactLinks", Map.of(
                        "download", "/download-tests/" + specId,
                        "coverageJson", "/coverage/" + specId
                )
        );
    }

    private static String buildCoverageHtml(CoverageReportDto r) {
        return """
                <!DOCTYPE html>
                <html><head><meta charset="utf-8"/><title>Coverage report</title>
                <style>body{font-family:system-ui,sans-serif;max-width:640px;margin:2rem auto}table{border-collapse:collapse;width:100%%}td,th{border:1px solid #ccc;padding:.5rem}</style>
                </head><body>
                <h1>API test coverage</h1>
                <p>Generated: %s</p>
                <table>
                <tr><th>Metric</th><th>Value</th></tr>
                <tr><td>Endpoint coverage (%%)</td><td>%s</td></tr>
                <tr><td>Response code coverage (%%)</td><td>%s</td></tr>
                <tr><td>Method coverage (%%)</td><td>%s</td></tr>
                <tr><td>Total endpoints</td><td>%d</td></tr>
                <tr><td>Endpoints with tests</td><td>%d</td></tr>
                <tr><td>Documented response pairs</td><td>%d</td></tr>
                <tr><td>Covered response pairs</td><td>%d</td></tr>
                </table>
                </body></html>
                """.formatted(
                r.getGeneratedTime() == null ? "" : r.getGeneratedTime(),
                r.getEndpointCoverage(),
                r.getResponseCodeCoverage(),
                r.getMethodCoverage(),
                r.getTotalEndpoints(),
                r.getTestedEndpoints(),
                r.getTotalDocumentedResponsePairs(),
                r.getTestedResponsePairs()
        );
    }

    private Path findSpecPath(String specId) {
        Path specFolder = specsDir.resolve(specId);
        if (!Files.exists(specFolder)) {
            return null;
        }
        try (Stream<Path> files = Files.list(specFolder)) {
            List<Path> matches = files
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String n = p.getFileName().toString().toLowerCase();
                        return n.endsWith(".json") || n.endsWith(".yaml") || n.endsWith(".yml");
                    })
                    .toList();
            return matches.isEmpty() ? null : matches.get(0);
        } catch (IOException e) {
            throw new RuntimeException("Failed to search for specification file", e);
        }
    }

    @Override
    public CoverageReportDto getCoverage(String specId) {
        Path p = coverageDir.resolve(specId).resolve("coverage_report.json");
        if (Files.exists(p)) {
            try {
                return objectMapper.readValue(p.toFile(), CoverageReportDto.class);
            } catch (IOException e) {
                throw new RuntimeException("Failed to read coverage report", e);
            }
        }
        throw new CoverageNotFoundException("Coverage not found for specId=" + specId);
    }

    @Override
    public Path getGeneratedTestsZip(String specId) {
        Path zipPath = testsDir.resolve(specId).resolve("tests.zip");
        if (Files.exists(zipPath)) {
            return zipPath;
        }
        throw new ArtifactsNotFoundException("Generated tests not found for specId=" + specId);
    }

    @Override
    public Path getCoverageHtml(String specId) {
        Path htmlPath = coverageDir.resolve(specId).resolve("coverage_report.html");
        if (Files.exists(htmlPath)) {
            return htmlPath;
        }
        throw new CoverageNotFoundException("Coverage HTML not found for specId=" + specId);
    }

    private String extensionOf(String filename) {
        if (filename == null || filename.isBlank()) {
            return ".yaml";
        }
        String lower = filename.toLowerCase();
        if (lower.endsWith(".json")) return ".json";
        if (lower.endsWith(".yaml")) return ".yaml";
        if (lower.endsWith(".yml")) return ".yml";
        return ".yaml";
    }
}
