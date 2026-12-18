package com.imhear.backend.domain.member.dto;

import java.time.*;

public record TokenResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        Instant expiresAt,
        Instant refreshExpiresAt,
        Instant sessionExpiresAt,
        MemberProfile member) {
    public static TokenResponse from(IssuedTokens tokens) {
        return new TokenResponse(
                tokens.access().value(),
                "Bearer",
                Duration.between(tokens.access().issuedAt(), tokens.access().expiresAt())
                        .toSeconds(),
                tokens.access().expiresAt(),
                tokens.grant().refreshExpiresAt(),
                tokens.grant().absoluteExpiresAt(),
                tokens.member());
    }

    @Override
    public String toString() {
        return "TokenResponse[redacted]";
    }
}
