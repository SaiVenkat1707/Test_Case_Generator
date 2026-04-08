package com.saive.testcasegenerator.artifact;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.saive.testcasegenerator.model.TestCaseDefinition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class ArtifactGenerator {

    private final ObjectMapper objectMapper;

    @Value("${artifact.api-base-url:http://localhost:8080}")
    private String apiBaseUrl;

    public ArtifactGenerator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper.copy()
                .enable(SerializationFeature.INDENT_OUTPUT);
    }

    public void writeAll(Path baseDir, List<TestCaseDefinition> tests) throws IOException {
        Files.createDirectories(baseDir);
        Path junitDir = baseDir.resolve("junit");
        Path raDir = baseDir.resolve("restassured");
        Path postmanDir = baseDir.resolve("postman");
        Files.createDirectories(junitDir);
        Files.createDirectories(raDir);
        Files.createDirectories(postmanDir);

        Path jsonOut = baseDir.resolve("test-cases.json");
        objectMapper.writeValue(jsonOut.toFile(), tests);

        Files.writeString(joinDir(postmanDir, "collection.json"), buildPostmanCollection(tests), StandardCharsets.UTF_8);
        Files.writeString(joinDir(junitDir, "GeneratedApiTests.java"), buildJUnitClass(tests), StandardCharsets.UTF_8);
        Files.writeString(joinDir(raDir, "GeneratedRestAssuredTests.java"), buildRestAssuredClass(tests), StandardCharsets.UTF_8);
    }

    private static Path joinDir(Path dir, String name) throws IOException {
        Files.createDirectories(dir);
        return dir.resolve(name);
    }

    private String buildPostmanCollection(List<TestCaseDefinition> tests) throws IOException {
        Map<String, Object> info = Map.of(
                "name", "Generated API Tests",
                "schema", "https://schema.getpostman.com/json/collection/v2.1.0/collection.json"
        );
        List<Map<String, Object>> items = new ArrayList<>();
        int i = 0;
        for (TestCaseDefinition t : tests) {
            i++;
            Map<String, Object> request = new LinkedHashMap<>();
            request.put("method", t.getMethod() == null ? "GET" : t.getMethod().toUpperCase());
            request.put("header", headersToPostman(t.getInput() != null ? t.getInput().getHeaders() : null));
            String path = normalizePath(t.getEndpoint());
            String rawUrl = "{{baseUrl}}" + path;
            if (t.getInput() != null && t.getInput().getQuery() != null && !t.getInput().getQuery().isEmpty()) {
                rawUrl += buildQueryString(t.getInput().getQuery());
            }
            request.put("url", rawUrl);
            request.put("description", t.getDescription());

            boolean hasBody = t.getInput() != null
                    && t.getInput().getBody() != null
                    && !t.getInput().getBody().isEmpty();
            if (hasBody) {
                if (isUrlEncodedRequest(t)) {
                    List<Map<String, Object>> pairs = new ArrayList<>();
                    for (Map.Entry<String, Object> e : t.getInput().getBody().entrySet()) {
                        pairs.add(Map.of(
                                "key", e.getKey(),
                                "value", e.getValue() == null ? "" : String.valueOf(e.getValue()),
                                "type", "text"
                        ));
                    }
                    request.put("body", Map.of(
                            "mode", "urlencoded",
                            "urlencoded", pairs
                    ));
                } else {
                    String bodyJson = objectMapper.writeValueAsString(t.getInput().getBody());
                    request.put("body", Map.of(
                            "mode", "raw",
                            "raw", bodyJson,
                            "options", Map.of("raw", Map.of("language", "json"))
                    ));
                }
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", safeName(t.getTestId(), i));
            item.put("request", request);
            items.add(item);
        }

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("info", info);
        root.put("item", items);
        root.put("variable", List.of(Map.of("key", "baseUrl", "value", apiBaseUrl)));

        return objectMapper.writeValueAsString(root);
    }

    private static List<Map<String, String>> headersToPostman(Map<String, Object> headers) {
        List<Map<String, String>> list = new ArrayList<>();
        if (headers == null) {
            return list;
        }
        for (Map.Entry<String, Object> e : headers.entrySet()) {
            list.add(Map.of("key", e.getKey(), "value", e.getValue() == null ? "" : String.valueOf(e.getValue())));
        }
        return list;
    }

    private static String buildQueryString(Map<String, Object> query) {
        if (query == null || query.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("?");
        boolean first = true;
        for (Map.Entry<String, Object> e : query.entrySet()) {
            if (!first) {
                sb.append("&");
            }
            first = false;
            sb.append(urlEncode(e.getKey())).append("=").append(urlEncode(String.valueOf(e.getValue())));
        }
        return sb.toString();
    }

    private static String urlEncode(String s) {
        return java.net.URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private String buildRestAssuredClass(List<TestCaseDefinition> tests) {
        StringBuilder sb = new StringBuilder();
        sb.append("package generated;\n\n");
        sb.append("import io.restassured.http.ContentType;\n");
        sb.append("import org.junit.jupiter.api.BeforeAll;\n");
        sb.append("import org.junit.jupiter.api.Test;\n\n");
        sb.append("import static io.restassured.RestAssured.given;\n");
        sb.append("import static org.hamcrest.Matchers.containsString;\n\n");
        sb.append("/**\n * Auto-generated REST Assured tests. Set API_BASE_URL or edit base URI.\n */\n");
        sb.append("public class GeneratedRestAssuredTests {\n\n");
        sb.append("    @BeforeAll\n");
        sb.append("    static void setup() {\n");
        sb.append("        io.restassured.RestAssured.baseURI = System.getenv().getOrDefault(\"API_BASE_URL\", \"")
                .append(javaLiteral(apiBaseUrl)).append("\");\n");
        sb.append("    }\n\n");

        int i = 0;
        for (TestCaseDefinition t : tests) {
            i++;
            String mn = sanitizeJavaIdentifier(t.getTestId(), i);
            sb.append("    @Test\n");
            sb.append("    void test_").append(mn).append("() {\n");
            sb.append("        given()\n");
            boolean hasBody = t.getInput() != null
                    && t.getInput().getBody() != null
                    && !t.getInput().getBody().isEmpty();
            boolean urlEncoded = isUrlEncodedRequest(t);
            if (hasBody && urlEncoded) {
                sb.append("            .contentType(ContentType.URLENC)\n");
            } else if (hasBody) {
                sb.append("            .contentType(ContentType.JSON)\n");
            }
            appendHeaderLines(sb, headersWithoutContentType(t.getInput() != null ? t.getInput().getHeaders() : null));
            if (hasBody) {
                if (urlEncoded) {
                    appendFormParamLines(sb, t.getInput().getBody());
                } else {
                    String bodyLiteral;
                    try {
                        bodyLiteral = objectMapper.writeValueAsString(t.getInput().getBody());
                    } catch (Exception ignored) {
                        bodyLiteral = "{}";
                    }
                    sb.append("            .body(\"").append(escapeJavaString(bodyLiteral)).append("\")\n");
                }
            }
            sb.append("        .when()\n");
            sb.append("            .").append(methodToRestAssured(t.getMethod())).append("(\"")
                    .append(escapeJavaString(pathWithQuery(t))).append("\")\n");
            sb.append("        .then()\n");
            int status = t.getExpected() != null ? t.getExpected().getStatus() : 200;
            sb.append("            .statusCode(").append(status).append(")");
            appendBodyContainsAssertions(sb, t);
            sb.append(";\n");
            sb.append("    }\n\n");
        }
        sb.append("}\n");
        return sb.toString();
    }

    private String buildJUnitClass(List<TestCaseDefinition> tests) {
        StringBuilder sb = new StringBuilder();
        sb.append("package generated;\n\n");
        sb.append("import io.restassured.http.ContentType;\n");
        sb.append("import org.junit.jupiter.api.BeforeAll;\n");
        sb.append("import org.junit.jupiter.api.Test;\n\n");
        sb.append("import static io.restassured.RestAssured.given;\n");
        sb.append("import static org.hamcrest.Matchers.containsString;\n\n");
        sb.append("/**\n");
        sb.append(" * Auto-generated JUnit tests using REST Assured.\n");
        sb.append(" * Requires dependency: io.rest-assured:rest-assured (and JUnit 5).\n");
        sb.append(" */\n");
        sb.append("public class GeneratedApiTests {\n\n");

        sb.append("    @BeforeAll\n");
        sb.append("    static void setup() {\n");
        sb.append("        io.restassured.RestAssured.baseURI = System.getenv().getOrDefault(\"API_BASE_URL\", \"")
                .append(javaLiteral(apiBaseUrl)).append("\");\n");
        sb.append("    }\n\n");

        int i = 0;
        for (TestCaseDefinition t : tests) {
            i++;
            String mn = sanitizeJavaIdentifier(t.getTestId(), i);
            sb.append("    @Test\n");
            sb.append("    void test_").append(mn).append("() {\n");
            sb.append("        given()\n");
            boolean hasBody = t.getInput() != null
                    && t.getInput().getBody() != null
                    && !t.getInput().getBody().isEmpty();
            boolean urlEncoded = isUrlEncodedRequest(t);
            if (hasBody && urlEncoded) {
                sb.append("            .contentType(ContentType.URLENC)\n");
            } else if (hasBody) {
                sb.append("            .contentType(ContentType.JSON)\n");
            }
            appendHeaderLines(sb, headersWithoutContentType(t.getInput() != null ? t.getInput().getHeaders() : null));

            if (hasBody) {
                if (urlEncoded) {
                    appendFormParamLines(sb, t.getInput().getBody());
                } else {
                    String bodyLiteral;
                    try {
                        bodyLiteral = objectMapper.writeValueAsString(t.getInput().getBody());
                    } catch (Exception ignored) {
                        bodyLiteral = "{}";
                    }
                    sb.append("            .body(\"").append(escapeJavaString(bodyLiteral)).append("\")\n");
                }
            }
            sb.append("        .when()\n");
            sb.append("            .").append(methodToRestAssured(t.getMethod())).append("(\"")
                    .append(escapeJavaString(pathWithQuery(t))).append("\")\n");
            sb.append("        .then()\n");
            int status = t.getExpected() != null ? t.getExpected().getStatus() : 200;
            sb.append("            .statusCode(").append(status).append(")");
            appendBodyContainsAssertions(sb, t);
            sb.append(";\n");
            sb.append("    }\n\n");
        }

        sb.append("}\n");
        return sb.toString();
    }

    private static boolean isUrlEncodedRequest(TestCaseDefinition t) {
        if (t.getInput() == null || t.getInput().getHeaders() == null) {
            return false;
        }
        Object ct = t.getInput().getHeaders().get("Content-Type");
        if (ct == null) {
            return false;
        }
        return String.valueOf(ct).toLowerCase().contains("application/x-www-form-urlencoded");
    }

    private static Map<String, Object> headersWithoutContentType(Map<String, Object> headers) {
        if (headers == null || headers.isEmpty()) {
            return headers;
        }
        Map<String, Object> copy = new HashMap<>(headers);
        copy.remove("Content-Type");
        return copy;
    }

    private static void appendFormParamLines(StringBuilder sb, Map<String, Object> body) {
        if (body == null || body.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Object> e : body.entrySet()) {
            sb.append("            .formParam(\"")
                    .append(escapeJavaString(e.getKey()))
                    .append("\", \"")
                    .append(escapeJavaString(e.getValue() == null ? "" : String.valueOf(e.getValue())))
                    .append("\")\n");
        }
    }

    private static void appendBodyContainsAssertions(StringBuilder sb, TestCaseDefinition t) {
        if (t.getExpected() == null || t.getExpected().getBodyContains() == null || t.getExpected().getBodyContains().isEmpty()) {
            return;
        }
        for (String fragment : t.getExpected().getBodyContains()) {
            if (fragment == null || fragment.isBlank()) continue;
            sb.append("\n            .body(containsString(\"").append(escapeJavaString(fragment)).append("\"))");
        }
    }

    private static String methodToRestAssured(String method) {
        if (method == null) {
            return "get";
        }
        return switch (method.toUpperCase()) {
            case "POST" -> "post";
            case "PUT" -> "put";
            case "PATCH" -> "patch";
            case "DELETE" -> "delete";
            case "HEAD" -> "head";
            case "OPTIONS" -> "options";
            default -> "get";
        };
    }

    private static void appendHeaderLines(StringBuilder sb, Map<String, Object> headers) {
        if (headers == null || headers.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Object> e : headers.entrySet()) {
            sb.append("            .header(\"")
                    .append(escapeJavaString(e.getKey()))
                    .append("\", \"")
                    .append(escapeJavaString(String.valueOf(e.getValue())))
                    .append("\")\n");
        }
    }

    private static String pathWithQuery(TestCaseDefinition t) {
        String p = normalizePath(t.getEndpoint());
        if (t.getInput() != null && t.getInput().getQuery() != null && !t.getInput().getQuery().isEmpty()) {
            return p + buildQueryString(t.getInput().getQuery());
        }
        return p;
    }

    private static String safeName(String testId, int fallback) {
        if (testId != null && !testId.isBlank()) {
            return testId;
        }
        return "Request_" + fallback;
    }

    private static String sanitizeJavaIdentifier(String testId, int fallback) {
        String base = testId == null ? "tc" + fallback : testId;
        String cleaned = base.replaceAll("[^a-zA-Z0-9_]", "_");
        if (cleaned.isEmpty() || Character.isDigit(cleaned.charAt(0))) {
            cleaned = "tc_" + fallback;
        }
        return cleaned;
    }

    private static String escapeJavaString(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static String javaLiteral(String s) {
        return escapeJavaString(s == null ? "" : s);
    }

    private static String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "/";
        }
        String p = path.trim();
        if (!p.startsWith("/")) {
            p = "/" + p;
        }
        return p;
    }
}
