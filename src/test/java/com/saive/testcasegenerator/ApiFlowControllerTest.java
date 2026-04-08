package com.saive.testcasegenerator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ApiFlowControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void fullControllerFlow_uploadGenerateCoverageAndDownload() throws Exception {
        byte[] specBytes = readResource("openapi/spec_with_request_body.yaml");
        MockMultipartFile file = new MockMultipartFile(
                "file",
                "spec_with_request_body.yaml",
                "application/x-yaml",
                specBytes
        );

        MvcResult uploadResult = mockMvc.perform(multipart("/upload-spec").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.specId").exists())
                .andReturn();

        JsonNode uploadJson = objectMapper.readTree(uploadResult.getResponse().getContentAsString());
        String specId = uploadJson.get("specId").asText();
        assertNotNull(specId);
        assertFalse(specId.isBlank());

        String generateBody = objectMapper.writeValueAsString(new GenerateReq(specId));
        mockMvc.perform(post("/generate-tests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(generateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.specId").value(specId))
                .andExpect(jsonPath("$.testCount").exists())
                .andExpect(jsonPath("$.artifactLinks.download").value("/download-tests/" + specId))
                .andExpect(jsonPath("$.artifactLinks.coverageJson").value("/coverage/" + specId));

        mockMvc.perform(get("/coverage/{specId}", specId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.endpointCoverage").exists())
                .andExpect(jsonPath("$.responseCodeCoverage").exists())
                .andExpect(jsonPath("$.methodCoverage").exists());

        mockMvc.perform(get("/coverage/{specId}/html", specId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));

        mockMvc.perform(get("/download-tests/{specId}", specId))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("tests.zip")));

        // Storage sanity checks at expected Phase 9 paths.
        assertTrue(Files.exists(Path.of("storage", "specs", specId)), "Missing storage/specs/{specId}");
        assertTrue(Files.exists(Path.of("storage", "tests", specId, "tests.zip")), "Missing tests.zip");
        assertTrue(Files.exists(Path.of("storage", "coverage", specId, "coverage_report.json")), "Missing coverage report json");
    }

    private static byte[] readResource(String resourcePath) throws Exception {
        try (InputStream in = ApiFlowControllerTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Resource not found: " + resourcePath);
            return in.readAllBytes();
        }
    }

    private record GenerateReq(String specId) {}
}

