package com.imhear.backend.domain.member.domain;

import java.util.Locale;
import java.util.regex.Pattern;

public final class EmailAddress {
    private static final Pattern VALID = Pattern.compile(
            "[A-Za-z0-9.!#$%&'*+/=?^_{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)+");

    private EmailAddress() {}

    public static String normalize(String value) {
        if (value == null
                || value.length() > 254
                || !VALID.matcher(value.strip()).matches()) {
            throw new IllegalArgumentException("Invalid email address");
        }
        return value.strip().toLowerCase(Locale.ROOT);
    }
}
