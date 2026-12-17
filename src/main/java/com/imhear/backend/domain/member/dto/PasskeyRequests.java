package com.imhear.backend.domain.member.dto;

import jakarta.validation.constraints.*;
import tools.jackson.databind.JsonNode;

public final class PasskeyRequests {
    private PasskeyRequests() {}

    public enum Purpose {
        SIGNUP,
        RECOVER,
        PASSWORD_RESET
    }

    public record Email(
            @NotBlank @jakarta.validation.constraints.Email @Size(max = 254) String email, @NotNull Purpose purpose) {
        @Override
        public String toString() {
            return "Email[redacted]";
        }
    }

    public record Confirm(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token) {
        @Override
        public String toString() {
            return "Confirm[redacted]";
        }
    }

    public record Signup(
            @Size(max = 30) @Pattern(regexp = "[^\\p{Cntrl}]*") String displayName,
            @NotNull @AssertTrue Boolean termsAccepted,
            @NotNull @AssertTrue Boolean privacyAccepted,
            @NotNull Boolean investmentProfileConsent) {}

    public record Recover(@NotBlank @Size(max = 80) String recoveryCode) {
        @Override
        public String toString() {
            return "Recover[redacted]";
        }
    }

    public record Finish(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String ceremonyId, @NotNull JsonNode credential) {
        @Override
        public String toString() {
            return "Finish[redacted]";
        }
    }
}
