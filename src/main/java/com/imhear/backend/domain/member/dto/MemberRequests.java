package com.imhear.backend.domain.member.dto;

import jakarta.validation.constraints.*;

public final class MemberRequests {
    private MemberRequests() {}

    public record Register(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 15, max = 128) String password,
            @NotBlank @Size(min = 2, max = 30) @Pattern(regexp = "[^\\p{Cntrl}]+") String displayName,
            @NotNull @AssertTrue Boolean termsAccepted,
            @NotNull @AssertTrue Boolean privacyAccepted,
            @NotNull Boolean investmentProfileConsent) {
        public Register {
            email = email == null ? null : email.strip();
            displayName = displayName == null ? null : displayName.strip();
        }

        @Override
        public String toString() {
            return "Register[redacted]";
        }
    }

    public record Login(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 128) String password) {
        public Login {
            email = email == null ? null : email.strip();
        }

        @Override
        public String toString() {
            return "Login[redacted]";
        }
    }

    public record EmailRequest(@NotBlank @Email @Size(max = 254) String email) {
        public EmailRequest {
            email = email == null ? null : email.strip();
        }

        @Override
        public String toString() {
            return "EmailRequest[redacted]";
        }
    }

    public record Verify(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token,
            @NotBlank @Size(min = 15, max = 128) String password) {
        @Override
        public String toString() {
            return "Verify[redacted]";
        }
    }
}
