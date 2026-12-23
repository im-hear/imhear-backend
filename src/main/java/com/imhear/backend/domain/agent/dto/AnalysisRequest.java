package com.imhear.backend.domain.agent.dto;

import jakarta.validation.constraints.*;

public record AnalysisRequest(
        @NotBlank @Pattern(regexp = "005930|000660|035420|005380|035720|373220|086280") String symbol,
        @NotBlank @Size(max = 500) String query) {
    @Override
    public String toString() {
        return "AnalysisRequest[redacted]";
    }
}
