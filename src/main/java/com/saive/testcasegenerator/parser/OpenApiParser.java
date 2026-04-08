package com.saive.testcasegenerator.parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.saive.testcasegenerator.model.ApiMetadata;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

@Component
public class OpenApiParser {

    private final ObjectMapper jsonMapper = new ObjectMapper();
    private final ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());

    public ApiMetadata parse(Path specPath) {
        try {
            byte[] bytes = Files.readAllBytes(specPath);
            String filename = specPath.getFileName().toString().toLowerCase();

            JsonNode root;
            if (filename.endsWith(".yaml") || filename.endsWith(".yml")) {
                root = yamlMapper.readTree(bytes);
            } else {
                root = jsonMapper.readTree(bytes);
            }

            return extractMetadata(root);
        } catch (IOException e) {
            throw new RuntimeException("Failed to parse OpenAPI specification: " + e.getMessage(), e);
        }
    }

    private ApiMetadata extractMetadata(JsonNode root) {
        List<ApiMetadata.Endpoint> endpoints = new ArrayList<>();

        JsonNode pathsNode = root.get("paths");
        if (pathsNode != null && pathsNode.isObject()) {
            Iterator<String> pathNames = pathsNode.fieldNames();
            while (pathNames.hasNext()) {
                String path = pathNames.next();
                JsonNode pathItem = pathsNode.get(path);

                Iterator<String> methodNames = pathItem.fieldNames();
                while (methodNames.hasNext()) {
                    String method = methodNames.next();
                    // Skip non-HTTP method fields like "parameters"
                    if (!isHttpMethod(method)) {
                        continue;
                    }
                    JsonNode operation = pathItem.get(method);

                    List<String> parameters = new ArrayList<>();
                    JsonNode paramsNode = operation.get("parameters");
                    if (paramsNode != null && paramsNode.isArray()) {
                        for (JsonNode p : paramsNode) {
                            String name = p.has("name") ? p.get("name").asText() : "";
                            String in = p.has("in") ? p.get("in").asText() : "";
                            boolean required = p.has("required") && p.get("required").asBoolean(false);
                            JsonNode schemaNode = resolveRef(p.get("schema"), root);
                            String type = extractParamType(schemaNode);
                            parameters.add(name + "@" + in + "|required=" + required + "|type=" + type);
                        }
                    }

                    // Extract requestBody schema (used by Phase 3 rule generation)
                    Object requestSchema = extractRequestBodySchema(operation, root);

                    List<Integer> responseCodes = new ArrayList<>();
                    JsonNode responsesNode = operation.get("responses");
                    if (responsesNode != null && responsesNode.isObject()) {
                        Iterator<String> statusCodes = responsesNode.fieldNames();
                        while (statusCodes.hasNext()) {
                            String codeStr = statusCodes.next();
                            try {
                                int code = Integer.parseInt(codeStr);
                                responseCodes.add(code);
                            } catch (NumberFormatException ignored) {
                                // status "default" or non-numeric, skip
                            }
                        }
                    }

                    // Operation may set security: [] to disable auth even if global security exists.
                    JsonNode securityNode = operation.get("security");
                    if (securityNode == null) {
                        securityNode = root.get("security");
                    }
                    boolean authRequired = securityNode != null && securityNode.isArray() && securityNode.size() > 0;
                    List<String> securityScopes = extractSecurityScopes(securityNode);

                    String requestMediaType = null;
                    if (requestSchema instanceof Map<?, ?> rs) {
                        Object mt = rs.get("mediaType");
                        if (mt != null) {
                            requestMediaType = String.valueOf(mt);
                        }
                    }

                    ApiMetadata.Endpoint endpoint = ApiMetadata.Endpoint.builder()
                            .path(path)
                            .method(method.toUpperCase())
                            .parameters(parameters)
                            .requestSchema(requestSchema)
                            .responseCodes(responseCodes)
                            .authenticationRequired(authRequired)
                            .securityScopes(securityScopes)
                            .requestMediaType(requestMediaType)
                            .build();
                    endpoints.add(endpoint);
                }
            }
        }

        return ApiMetadata.builder()
                .endpoints(endpoints)
                .build();
    }

    private Object extractRequestBodySchema(JsonNode operation, JsonNode root) {
        if (operation == null || operation.isMissingNode() || operation.isNull()) {
            return null;
        }
        JsonNode requestBody = operation.get("requestBody");
        if (requestBody == null || requestBody.isNull() || requestBody.isMissingNode()) {
            return null;
        }

        boolean required = requestBody.has("required") && requestBody.get("required").asBoolean(false);
        JsonNode content = requestBody.get("content");
        if (content == null || !content.isObject()) {
            return requestBodyPlaceholder(required);
        }

        // Prefer form-encoded APIs (e.g. Slack) over JSON when both exist.
        String chosenMedia = null;
        JsonNode chosenSchemaNode = null;
        List<String> preferredMedia = List.of(
                "application/x-www-form-urlencoded",
                "multipart/form-data",
                "application/json"
        );
        for (String media : preferredMedia) {
            if (content.has(media)) {
                JsonNode mediaNode = content.get(media);
                if (mediaNode == null || !mediaNode.isObject()) continue;
                JsonNode schemaNode = mediaNode.get("schema");
                if (schemaNode == null || schemaNode.isNull() || schemaNode.isMissingNode()) continue;
                chosenMedia = media;
                chosenSchemaNode = resolveRef(schemaNode, root);
                break;
            }
        }
        if (chosenSchemaNode == null) {
            Iterator<String> mediaTypes = content.fieldNames();
            while (mediaTypes.hasNext()) {
                String mt = mediaTypes.next();
                JsonNode mediaNode = content.get(mt);
                if (mediaNode == null || !mediaNode.isObject()) continue;
                JsonNode schemaNode = mediaNode.get("schema");
                if (schemaNode == null || schemaNode.isNull() || schemaNode.isMissingNode()) continue;
                chosenMedia = mt;
                chosenSchemaNode = resolveRef(schemaNode, root);
                break;
            }
        }

        if (chosenSchemaNode == null) {
            return requestBodyPlaceholder(required);
        }

        Object schema = jsonMapper.convertValue(chosenSchemaNode, Object.class);
        Map<String, Object> wrapped = new HashMap<>();
        wrapped.put("required", required);
        wrapped.put("schema", schema);
        wrapped.put("mediaType", chosenMedia != null ? chosenMedia : "application/json");
        return wrapped;
    }

    private static List<String> extractSecurityScopes(JsonNode securityNode) {
        if (securityNode == null || !securityNode.isArray()) {
            return Collections.emptyList();
        }
        List<String> scopes = new ArrayList<>();
        for (JsonNode req : securityNode) {
            if (req == null || !req.isObject()) continue;
            Iterator<String> names = req.fieldNames();
            while (names.hasNext()) {
                String schemeName = names.next();
                JsonNode scopeArr = req.get(schemeName);
                if (scopeArr != null && scopeArr.isArray()) {
                    for (JsonNode s : scopeArr) {
                        if (s != null && s.isTextual()) {
                            scopes.add(s.asText());
                        }
                    }
                }
            }
        }
        return scopes;
    }

    /** Map.of does not allow null values; requestBody may have content object but no schema. */
    private static Map<String, Object> requestBodyPlaceholder(boolean required) {
        Map<String, Object> m = new HashMap<>();
        m.put("required", required);
        m.put("schema", null);
        m.put("mediaType", "application/json");
        return m;
    }

    private String extractParamType(JsonNode schemaNode) {
        if (schemaNode == null || schemaNode.isNull() || schemaNode.isMissingNode()) {
            return "any";
        }
        JsonNode t = schemaNode.get("type");
        if (t != null && t.isTextual()) {
            return t.asText();
        }
        // handle arrays like: { type: array, items: { type: ... } }
        if (schemaNode.has("items")) {
            JsonNode items = schemaNode.get("items");
            if (items != null) {
                JsonNode itemType = items.get("type");
                if (itemType != null && itemType.isTextual()) {
                    return "array<" + itemType.asText() + ">";
                }
            }
        }
        return "any";
    }

    /**
     * Minimal $ref resolver for local refs like: #/components/schemas/Foo
     * so schema/type extraction works for real-world OpenAPI files.
     */
    private JsonNode resolveRef(JsonNode node, JsonNode root) {
        if (node == null || root == null) {
            return node;
        }
        if (!node.has("$ref")) {
            return node;
        }

        JsonNode current = node;
        int safety = 0;
        while (current != null && current.has("$ref") && safety < 10) {
            safety++;
            JsonNode refNode = current.get("$ref");
            if (refNode == null || !refNode.isTextual()) {
                break;
            }

            String ref = refNode.asText();
            if (ref == null || ref.isBlank() || !ref.startsWith("#/")) {
                break;
            }

            // Decode JSON-pointer-ish escaping (~1 => /, ~0 => ~)
            String pointer = ref.substring(2);
            String[] parts = pointer.split("/");
            JsonNode target = root;
            for (String part : parts) {
                if (target == null) break;
                String decoded = part.replace("~1", "/").replace("~0", "~");
                target = target.get(decoded);
            }

            if (target == null) {
                break;
            }

            current = target;
        }

        return current;
    }

    private boolean isHttpMethod(String name) {
        String m = name.toLowerCase();
        return m.equals("get") || m.equals("post") || m.equals("put") || m.equals("delete")
                || m.equals("patch") || m.equals("head") || m.equals("options");
    }
}

