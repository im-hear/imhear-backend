package com.imhear.backend.domain.member.domain;
/** SMTP 경계에서만 사용하는 비밀값이며 API 응답에 포함하지 않는다. */
public record VerificationDelivery(String email, String token) {
    @Override
    public String toString() {
        return "VerificationDelivery[redacted]";
    }
}
