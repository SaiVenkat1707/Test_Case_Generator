package com.saive.testcasegenerator.validation;

import com.saive.testcasegenerator.model.TestCaseDefinition;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class TestCaseDeduplicator {

    public List<TestCaseDefinition> dedupe(List<TestCaseDefinition> tests) {
        if (tests == null || tests.isEmpty()) {
            return List.of();
        }
        Map<String, TestCaseDefinition> unique = new LinkedHashMap<>();
        for (TestCaseDefinition t : tests) {
            if (t == null) continue;
            String k = keyOf(t);
            TestCaseDefinition existing = unique.get(k);
            if (existing == null) {
                unique.put(k, t);
            } else if (preferSemantic(t, existing)) {
                unique.put(k, t);
            }
        }
        return new ArrayList<>(unique.values());
    }

    private String keyOf(TestCaseDefinition t) {
        String method = t.getMethod() == null ? "" : t.getMethod().toUpperCase();
        String endpoint = t.getEndpoint() == null ? "" : t.getEndpoint();
        String desc = t.getDescription() == null ? "" : t.getDescription();
        int status = (t.getExpected() == null) ? -1 : t.getExpected().getStatus();
        return method + "|" + endpoint + "|" + status + "|" + desc;
    }

    /** If LLM and rules produce the same fingerprint, keep semantic so downloads are not rule-only. */
    private boolean preferSemantic(TestCaseDefinition incoming, TestCaseDefinition kept) {
        if (incoming.getType() != TestCaseDefinition.TestType.SEMANTIC) {
            return false;
        }
        return kept.getType() != TestCaseDefinition.TestType.SEMANTIC;
    }
}

