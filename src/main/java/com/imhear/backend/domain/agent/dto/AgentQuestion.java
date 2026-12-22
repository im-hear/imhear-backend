package com.imhear.backend.domain.agent.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AgentQuestion(@NotBlank @Size(max = 500) String query, @Pattern(regexp = "[0-9]{6}") String symbol) {
    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unexpected agent question field");
    }

    @Override
    public String toString() {
        return "AgentQuestion[redacted]";
    }
}
