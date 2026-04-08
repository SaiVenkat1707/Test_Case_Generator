package com.saive.testcasegenerator.generator;

import java.util.List;

/**
 * Optional {@code expected.bodyContains} fragments for generated REST Assured assertions.
 * Best-effort: many JSON APIs include a substring {@code "error"} or {@code "detail"} in 4xx bodies.
 */
public final class ExpectedResponseHints {

    private ExpectedResponseHints() {
    }

    /** Single fragment likely to appear in JSON error payloads (avoid AND-chaining many matchers). */
    public static List<String> forClientErrorStatus(int status) {
        if (status >= 400 && status < 500) {
            return List.of("error");
        }
        return null;
    }

    /** When success responses use a boolean flag (e.g. Slack {@code ok:true}). */
    public static List<String> forLikelySuccessJson() {
        return List.of("\"ok\"");
    }
}
