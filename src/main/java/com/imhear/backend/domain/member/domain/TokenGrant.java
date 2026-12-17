package com.imhear.backend.domain.member.domain;

import java.time.Instant;

public record TokenGrant(
        String memberId, String sessionId, Instant issuedAt, Instant refreshExpiresAt, Instant absoluteExpiresAt) {}
