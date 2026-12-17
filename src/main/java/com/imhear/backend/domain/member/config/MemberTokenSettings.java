package com.imhear.backend.domain.member.config;

import com.imhear.backend.domain.member.domain.TokenTtlPolicy;
import jakarta.validation.constraints.*;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("member.tokens")
public record MemberTokenSettings(
        @NotBlank String issuer,
        @NotBlank String audience,
        @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String keyId,
        @NotBlank String privateKeyFile,
        @NotBlank String publicJwksFile,
        @NotNull Duration accessTtl,
        @NotNull Duration refreshIdleTtl,
        @NotNull Duration absoluteTtl,
        @Min(1) @Max(50) int maxSessions,
        @NotBlank String namespace) {
    public TokenTtlPolicy policy() {
        return new TokenTtlPolicy(accessTtl, refreshIdleTtl, absoluteTtl, maxSessions);
    }

    @Override
    public String toString() {
        return "MemberTokenSettings[redacted]";
    }
}
