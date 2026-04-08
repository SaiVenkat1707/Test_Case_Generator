package com.saive.testcasegenerator.controller;

import com.saive.testcasegenerator.api.dto.GenerateTestsRequest;
import com.saive.testcasegenerator.model.CoverageReportDto;
import com.saive.testcasegenerator.service.TestCaseGeneratorService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.util.Map;

@RestController
@CrossOrigin(origins = "*")
public class TestCaseController {

    private final TestCaseGeneratorService testCaseGeneratorService;

    public TestCaseController(TestCaseGeneratorService testCaseGeneratorService) {
        this.testCaseGeneratorService = testCaseGeneratorService;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }

    @PostMapping(value = "/upload-spec", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> uploadSpec(@RequestPart("file") MultipartFile file) {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body(
                    Map.of("error", Map.of("code", "EMPTY_FILE", "message", "Uploaded file is empty"))
            );
        }
        String filename = file.getOriginalFilename();
        if (filename == null || !(filename.toLowerCase().endsWith(".json")
                || filename.toLowerCase().endsWith(".yaml")
                || filename.toLowerCase().endsWith(".yml"))) {
            return ResponseEntity.badRequest().body(
                    Map.of("error", Map.of("code", "INVALID_SPEC", "message", "Only JSON or YAML files are supported"))
            );
        }
        try {
            String specId = testCaseGeneratorService.storeSpecification(filename, file.getBytes());
            return ResponseEntity.ok(Map.of(
                    "specId", specId,
                    "status", "UPLOADED"
            ));
        } catch (Exception e) {
            String msg = e.getMessage();
            if (msg == null || msg.isBlank()) {
                msg = "Storage failed: " + e.getClass().getSimpleName();
            }
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(
                    Map.of("error", Map.of("code", "STORAGE_ERROR", "message", msg))
            );
        }
    }

    @PostMapping("/generate-tests")
    public ResponseEntity<Map<String, Object>> generateTests(@Valid @RequestBody GenerateTestsRequest body) {
        String specId = body.getSpecId();
        if (specId == null || specId.isBlank()) {
            return ResponseEntity.badRequest().body(
                    Map.of("error", Map.of("code", "MISSING_SPEC_ID", "message", "specId is required"))
            );
        }
        Map<String, Object> result = testCaseGeneratorService.generateTests(specId);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/coverage/{specId}")
    public ResponseEntity<?> getCoverage(@PathVariable String specId) {
        CoverageReportDto report = testCaseGeneratorService.getCoverage(specId);
        return ResponseEntity.ok(report);
    }

    @GetMapping("/coverage/{specId}/html")
    public ResponseEntity<Resource> getCoverageHtml(@PathVariable String specId) {
        Path htmlPath = testCaseGeneratorService.getCoverageHtml(specId);
        FileSystemResource resource = new FileSystemResource(htmlPath);
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .body(resource);
    }

    @GetMapping("/download-tests/{specId}")
    public ResponseEntity<Resource> downloadTests(@PathVariable String specId) {
        Path zipPath = testCaseGeneratorService.getGeneratedTestsZip(specId);
        FileSystemResource resource = new FileSystemResource(zipPath);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + zipPath.getFileName())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(resource);
    }
}

