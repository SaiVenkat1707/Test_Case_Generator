package com.saive.testcasegenerator.generator;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Schema- and name-aware sample values: arrays, timestamps, email format, not generic "sample_value".
 */
final class SampleValueGenerator {

    private SampleValueGenerator() {
    }

    static Object validSample(String fieldName, Map<?, ?> fieldSchema) {
        if (fieldSchema == null) {
            return heuristicString(fieldName, true);
        }
        String type = fieldSchema.get("type") == null ? "string" : String.valueOf(fieldSchema.get("type")).toLowerCase();
        String fmt = fieldSchema.get("format") == null ? null : String.valueOf(fieldSchema.get("format")).toLowerCase();
        String n = fieldName == null ? "" : fieldName.toLowerCase();

        if ("email".equals(fmt) || n.contains("email")) {
            return "valid.user@example.com";
        }
        if ("date-time".equals(fmt) || "date".equals(fmt) || n.contains("_ts") || n.contains("timestamp") || n.endsWith("_at")) {
            return isoOrUnixTimestamp(fieldSchema, n);
        }
        if ("uuid".equals(fmt) || n.contains("uuid")) {
            return "550e8400-e29b-41d4-a716-446655440000";
        }
        if ("uri".equals(fmt) || n.contains("url") || n.endsWith("uri")) {
            return "https://example.com/path";
        }
        if (n.contains("token") || n.contains("secret") || n.contains("password")) {
            return "xoxb-test-token-placeholder";
        }
        if (n.contains("channel") || (n.endsWith("_id") && n.contains("channel"))) {
            return "C01234567";
        }
        if (n.endsWith("_id") && n.contains("user")) {
            return "U01234567";
        }
        if (n.endsWith("_id") || "team".equals(n)) {
            return "T01234567";
        }
        if (n.equals("users") || (n.contains("user") && "array".equals(type))) {
            return List.of("U11111111", "U22222222");
        }
        if (n.equals("limit") || n.equals("count") || n.contains("offset") || n.contains("page")) {
            return validNumberInRange(fieldSchema, 50);
        }

        if ("array".equals(type)) {
            return sampleArray(fieldName, fieldSchema);
        }

        return switch (type) {
            case "integer" -> validNumberInRange(fieldSchema, 1);
            case "number" -> {
                Number v = validNumberInRange(fieldSchema, 1);
                yield v.doubleValue();
            }
            case "boolean" -> true;
            case "object" -> Map.of();
            default -> validStringForConstraints(fieldSchema, fieldName);
        };
    }

    private static Object isoOrUnixTimestamp(Map<?, ?> fieldSchema, String fieldName) {
        Number min = toNumber(fieldSchema.get("minimum"));
        Number max = toNumber(fieldSchema.get("maximum"));
        long now = Instant.now().getEpochSecond();
        if (min != null && max != null) {
            long lo = min.longValue();
            long hi = max.longValue();
            long mid = lo + (hi - lo) / 2;
            return mid;
        }
        if (min != null) {
            return min.longValue() + 3600;
        }
        if (max != null) {
            return max.longValue() - 3600;
        }
        // Default: plausible Unix ts (not magic "1")
        if (fieldName != null && fieldName.toLowerCase().contains("expiration")) {
            return now + 86400 * 7;
        }
        return now;
    }

    private static List<Object> sampleArray(String fieldName, Map<?, ?> fieldSchema) {
        Object itemsObj = fieldSchema.get("items");
        if (itemsObj instanceof Map<?, ?> items) {
            Object itemSample = validSample(fieldName + "_item", items);
            List<Object> out = new ArrayList<>();
            out.add(itemSample);
            if (itemSample instanceof String) {
                out.add("U99999999");
            } else if (itemSample instanceof Number) {
                out.add(((Number) itemSample).intValue() + 1);
            }
            return out;
        }
        return List.of("item_a", "item_b");
    }

    static Object invalidEmailSample() {
        return "not_a_valid_email";
    }

    static Object emptyStringSample() {
        return "";
    }

    private static String validStringForConstraints(Map<?, ?> fieldSchema, String fieldName) {
        Integer minL = toInt(fieldSchema.get("minLength"));
        Integer maxL = toInt(fieldSchema.get("maxLength"));
        String base = heuristicString(fieldName, true);
        if (minL != null && base.length() < minL) {
            base = (base + "xxxxxxxx").substring(0, minL);
        }
        if (maxL != null && base.length() > maxL) {
            base = base.substring(0, maxL);
        }
        return base;
    }

    private static Number validNumberInRange(Map<?, ?> fieldSchema, int fallback) {
        Number min = toNumber(fieldSchema.get("minimum"));
        Number max = toNumber(fieldSchema.get("maximum"));
        if (min != null && max != null) {
            double mid = (min.doubleValue() + max.doubleValue()) / 2.0;
            if ("integer".equals(String.valueOf(fieldSchema.get("type")).toLowerCase())) {
                return (int) Math.round(mid);
            }
            return mid;
        }
        if (min != null) {
            return min instanceof Integer ? min.intValue() + 1 : min.doubleValue() + 1.0;
        }
        if (max != null) {
            return max instanceof Integer ? max.intValue() - 1 : max.doubleValue() - 1.0;
        }
        return fallback;
    }

    private static String heuristicString(String fieldName, boolean valid) {
        if (fieldName == null || fieldName.isBlank()) {
            return valid ? "generic-example" : "";
        }
        String n = fieldName.toLowerCase();
        if (n.contains("email")) return valid ? "valid.user@example.com" : "";
        if (n.contains("domain") || n.contains("hostname") || n.contains("host")) {
            return valid ? "acme.example.com" : "";
        }
        if (n.contains("workspace") || n.contains("organization") || n.contains("company")) {
            return valid ? "acme-workspace" : "";
        }
        if (n.contains("slug") || n.contains("handle")) return valid ? "acme-team" : "";
        if (n.contains("locale") || n.contains("language")) return valid ? "en-US" : "";
        if (n.contains("country") || n.contains("region")) return valid ? "US" : "";
        if (n.contains("color") || n.contains("theme")) return valid ? "default" : "";
        if (n.contains("name") && !n.endsWith("_id")) return valid ? "Ada Lovelace" : "";
        if (n.contains("title")) return valid ? "Sample title" : "";
        if (n.contains("text") || n.contains("message")) return valid ? "Hello world" : "";
        if (n.contains("description")) return valid ? "Short description" : "";
        // Derive from field id: team_domain -> team-domain-example (not generic "field_value")
        return valid ? derivedPlaceholderFromFieldName(fieldName) : "";
    }

    /** e.g. team_domain -> team-domain-example */
    private static String derivedPlaceholderFromFieldName(String fieldName) {
        String s = fieldName.trim().replace('_', '-').replaceAll("[^a-zA-Z0-9\\-]", "");
        if (s.isEmpty()) {
            return "value-example";
        }
        if (s.length() > 48) {
            s = s.substring(0, 48);
        }
        return s.toLowerCase() + "-example";
    }

    private static Number toNumber(Object v) {
        if (v instanceof Number n) return n;
        if (v instanceof String s) {
            try {
                return Double.parseDouble(s);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private static Integer toInt(Object v) {
        if (v instanceof Integer i) return i;
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s) {
            try {
                return Integer.parseInt(s);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }
}
