package com.saive.testcasegenerator.api;

import com.saive.testcasegenerator.api.exceptions.ArtifactsNotFoundException;
import com.saive.testcasegenerator.api.exceptions.CoverageNotFoundException;
import com.saive.testcasegenerator.api.exceptions.SpecNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestControllerAdvice
public class ApiErrorHandler {

    @ExceptionHandler(SpecNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleSpecNotFound(SpecNotFoundException e) {
        return error(HttpStatus.NOT_FOUND, "SPEC_NOT_FOUND", e.getMessage());
    }

    @ExceptionHandler(CoverageNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleCoverageNotFound(CoverageNotFoundException e) {
        return error(HttpStatus.NOT_FOUND, "COVERAGE_NOT_FOUND", e.getMessage());
    }

    @ExceptionHandler(ArtifactsNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleArtifactsNotFound(ArtifactsNotFoundException e) {
        return error(HttpStatus.NOT_FOUND, "ARTIFACTS_NOT_FOUND", e.getMessage());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> handleResponseStatus(ResponseStatusException e) {
        HttpStatus status = HttpStatus.valueOf(e.getStatusCode().value());
        String reason = e.getReason();
        String msg = (reason != null && !reason.isBlank()) ? reason : status.getReasonPhrase();
        return error(status, "HTTP_" + status.value(), msg);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(fe -> fe.getField() + ": " + (fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "invalid"))
                .orElse("Validation failed");
        return error(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", msg);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, Object>> handleRuntime(RuntimeException e) {
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", fallbackMessage(e));
    }

    private ResponseEntity<Map<String, Object>> error(HttpStatus status, String code, String message) {
        String safe = (message == null || message.isBlank())
                ? "Request failed (" + code + ")"
                : message;
        return ResponseEntity.status(status).body(
                Map.of("error", Map.of("code", code, "message", safe))
        );
    }

    private static String fallbackMessage(Throwable e) {
        String m = e.getMessage();
        if (m != null && !m.isBlank()) {
            return m;
        }
        return e.getClass().getSimpleName() + " (no detail message from server)";
    }
}

