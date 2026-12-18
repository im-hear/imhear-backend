package com.imhear.backend.domain.member.dto;

import java.util.*;

public final class PasskeyResponses {
    private PasskeyResponses() {}

    public record Flow(String purpose, String email, boolean alreadyRegistered, String verificationId) {

        @Override
        public String toString() {
            return "Flow[redacted]";
        }
    }

    public record Options(String ceremonyId, Map<String, Object> publicKey) {
        @Override
        public String toString() {
            return "Options[redacted]";
        }
    }

    public record Enrollment(TokenResponse authentication, List<String> recoveryCodes) {
        @Override
        public String toString() {
            return "Enrollment[redacted]";
        }
    }

    public record Enrolled(IssuedTokens tokens, List<String> recoveryCodes) {
        @Override
        public String toString() {
            return "Enrolled[redacted]";
        }
    }
}
