package com.imhear.backend.domain.member.domain;

import java.time.Duration;

public record TokenTtlPolicy(Duration access, Duration refreshIdle, Duration absolute, int maxSessions) {
    public TokenTtlPolicy {
        if (access == null
                || refreshIdle == null
                || absolute == null
                || access.compareTo(Duration.ofSeconds(1)) < 0
                || access.compareTo(Duration.ofMinutes(15)) > 0
                || refreshIdle.compareTo(access) < 0
                || absolute.compareTo(refreshIdle) < 0
                || absolute.compareTo(Duration.ofDays(30)) > 0
                || maxSessions < 1
                || maxSessions > 50
                || access.getNano() != 0
                || refreshIdle.getNano() != 0
                || absolute.getNano() != 0) {
            throw new IllegalArgumentException("Invalid token lifetime policy");
        }
    }
}
