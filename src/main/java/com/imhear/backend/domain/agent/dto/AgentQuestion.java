package com.imhear.backend.domain.agent.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import tools.jackson.databind.JsonNode;

public record AgentQuestion(
        @NotBlank @Size(max = 500) String query,
        @Pattern(regexp = "[0-9]{6}") String symbol,
        @Size(max = 8) List<@NotNull @Valid HistoryTurn> history) {
    public AgentQuestion(String query, String symbol) {
        this(query, symbol, null);
    }

    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new IllegalArgumentException("Unexpected agent question field");
    }

    @Override
    public String toString() {
        return "AgentQuestion[redacted]";
    }

    public record HistoryTurn(
            @NotNull @Pattern(regexp = "user|assistant") String role, @NotBlank @Size(max = 500) String content) {
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        public static HistoryTurn fromJson(JsonNode value) {
            if (!value.isObject()
                    || value.size() != 2
                    || !value.path("role").isString()
                    || !value.path("content").isString()) {
                throw new IllegalArgumentException("Invalid agent history entry");
            }
            return new HistoryTurn(
                    value.path("role").asString(), value.path("content").asString());
        }

        @Override
        public String toString() {
            return "HistoryTurn[redacted]";
        }
    }
}
