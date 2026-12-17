package com.imhear.backend.domain.member.domain;

public record PasswordCredential(String memberId, String passwordHash, boolean active) {
    @Override
    public String toString() {
        return "PasswordCredential[redacted]";
    }
}
