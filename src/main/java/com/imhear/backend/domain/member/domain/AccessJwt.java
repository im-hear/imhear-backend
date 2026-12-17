package com.imhear.backend.domain.member.domain;

import java.time.Instant;

public record AccessJwt(String value, Instant issuedAt, Instant expiresAt) {
    @Override
    public String toString() {
        return "AccessJwt[redacted]";
    }
}
