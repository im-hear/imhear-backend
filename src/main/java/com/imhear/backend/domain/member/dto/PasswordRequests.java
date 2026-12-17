package com.imhear.backend.domain.member.dto;

import jakarta.validation.constraints.*;

public final class PasswordRequests {
    private PasswordRequests() {}

    public record Signup(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String verificationId,
            @NotBlank @Size(min = 8, max = 128) String password,
            @Size(max = 30) @Pattern(regexp = "[^\\p{Cntrl}]*") String displayName,
            @NotNull @AssertTrue Boolean termsAccepted,
            @NotNull @AssertTrue Boolean privacyAccepted,
            @NotNull Boolean investmentProfileConsent) {
        @Override
        public String toString() {
            return "Signup[redacted]";
        }
    }

    public record Password(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String verificationId,
            @NotBlank @Size(min = 8, max = 128) String password) {
        @Override
        public String toString() {
            return "Password[redacted]";
        }
    }

    public record Proof(@NotBlank @Size(max = 128) String password) {
        @Override
        public String toString() {
            return "Proof[redacted]";
        }
    }

    public record SecurityState(boolean passwordEnabled, boolean passkeyRegistered) {}
}
