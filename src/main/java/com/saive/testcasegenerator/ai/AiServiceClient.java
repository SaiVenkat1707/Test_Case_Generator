package com.saive.testcasegenerator.ai;

import com.saive.testcasegenerator.model.ApiMetadata;
import com.saive.testcasegenerator.model.TestCaseDefinition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

@Component
public class AiServiceClient {

    private final RestClient restClient;
    private final String aiServiceUrl;

    public AiServiceClient(
            RestClient.Builder restClientBuilder,
            @Value("${AI_SERVICE_URL:http://127.0.0.1:8001}") String aiServiceUrl,
            @Value("${AI_SERVICE_CONNECT_TIMEOUT_MS:10000}") int connectTimeoutMs,
            @Value("${AI_SERVICE_READ_TIMEOUT_MS:600000}") int readTimeoutMs
    ) {
        this.aiServiceUrl = aiServiceUrl;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeoutMs);
        factory.setReadTimeout(readTimeoutMs);

        this.restClient = restClientBuilder
                .requestFactory(factory)
                .build();
    }

    public SemanticGenerationResult generateSemanticTestsWithStatus(ApiMetadata metadata) {
        try {
            TestCaseDefinition[] response = restClient
                    .post()
                    .uri(aiServiceUrl + "/semantic-tests")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(metadata)
                    .retrieve()
                    .body(TestCaseDefinition[].class);

            if (response == null) {
                return new SemanticGenerationResult(
                        Collections.emptyList(),
                        "unavailable",
                        "AI service returned an empty response"
                );
            }
            List<TestCaseDefinition> list = Arrays.asList(response);
            if (list.isEmpty()) {
                return new SemanticGenerationResult(
                        list,
                        "ok",
                        "AI service responded OK but returned 0 semantic tests. "
                                + "Often the model output was not valid JSON, paths did not match the spec, or every case failed validation. "
                                + "Restart ai-service after updating ai-service/main.py; check the Python terminal for errors."
                );
            }
            return new SemanticGenerationResult(list, "ok", null);
        } catch (Exception e) {
            return new SemanticGenerationResult(
                    Collections.emptyList(),
                    "unavailable",
                    "AI service unreachable or failed: " + describeException(e)
            );
        }
    }

    private static String describeException(Throwable e) {
        String msg = e.getMessage();
        Throwable c = e.getCause();
        if (c != null && c.getMessage() != null && !c.getMessage().isBlank()) {
            String detail = c.getMessage();
            if (msg == null || msg.isBlank()) {
                return e.getClass().getSimpleName() + ": " + detail;
            }
            return e.getClass().getSimpleName() + ": " + msg + " (" + detail + ")";
        }
        if (msg != null && !msg.isBlank()) {
            return e.getClass().getSimpleName() + ": " + msg;
        }
        return e.getClass().getSimpleName();
    }

    public List<TestCaseDefinition> generateSemanticTests(ApiMetadata metadata) {
        return generateSemanticTestsWithStatus(metadata).tests();
    }

    public record SemanticGenerationResult(
            List<TestCaseDefinition> tests,
            String status,
            String message
    ) {
    }
}
