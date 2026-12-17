package com.imhear.backend.domain.member.domain;

import java.util.UUID;
import java.util.regex.Pattern;

public record RefreshHandle(String memberId, String sessionId, String secret) {
    private static final Pattern SECRET = Pattern.compile("[A-Za-z0-9_-]{43}");

    public RefreshHandle {
        if (!uuid(memberId)
                || !uuid(sessionId)
                || secret == null
                || !SECRET.matcher(secret).matches()) {
            throw new IllegalArgumentException("Invalid refresh token");
        }
    }

    public static RefreshHandle parse(String value) {
        if (value == null || value.length() != 117) {
            throw new IllegalArgumentException("Invalid refresh token");
        }
        String[] fields = value.split("\\.", -1);
        if (fields.length != 3) {
            throw new IllegalArgumentException("Invalid refresh token");
        }
        return new RefreshHandle(fields[0], fields[1], fields[2]);
    }

    public String value() {
        return memberId + "." + sessionId + "." + secret;
    }

    public static boolean uuid(String value) {
        if (value == null || value.length() != 36) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException error) {
            return false;
        }
    }

    @Override
    public String toString() {
        return "RefreshHandle[redacted]";
    }
}
