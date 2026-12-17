package com.imhear.backend.domain.member.config;

import jakarta.validation.constraints.*;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("member")
public record MemberSettings(
        @NotBlank String dbUrl,
        @NotBlank String dbUser,
        @NotBlank String dbPassword,
        @NotBlank String redisHost,
        @Min(1) @Max(65535) int redisPort,
        String redisPassword,
        @Min(0) @Max(15) int redisDatabase,
        @NotBlank String mailHost,
        @Min(1) @Max(65535) int mailPort,
        String mailUsername,
        String mailPassword,
        boolean mailStarttls,
        @NotBlank @Email String mailFrom,
        boolean cookieSecure) {
    @Override
    public String toString() {
        return "MemberSettings[redacted]";
    }
}
