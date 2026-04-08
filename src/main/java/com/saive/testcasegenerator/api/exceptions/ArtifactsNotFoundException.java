package com.saive.testcasegenerator.api.exceptions;

public class ArtifactsNotFoundException extends RuntimeException {
    public ArtifactsNotFoundException(String message) {
        super(message);
    }
}

