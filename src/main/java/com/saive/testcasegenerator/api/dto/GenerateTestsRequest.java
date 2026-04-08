package com.saive.testcasegenerator.api.dto;

import jakarta.validation.constraints.NotBlank;

public class GenerateTestsRequest {

    @NotBlank
    private String specId;

    public String getSpecId() {
        return specId;
    }

    public void setSpecId(String specId) {
        this.specId = specId;
    }
}

