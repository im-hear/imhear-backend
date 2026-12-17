package com.imhear.backend.domain.member.domain;

public record PasswordCredential(String memberId, String passwordHash, Member.Status status) {
    public boolean active() {
        return status == Member.Status.ACTIVE;
    }

    @Override
    public String toString() {
        return "PasswordCredential[redacted]";
    }
}
