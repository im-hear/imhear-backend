package com.imhear.backend.domain.member.config;

import jakarta.validation.constraints.*;
import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("member.passkeys")
public record PasskeySettings(
        @NotBlank String rpId,
        @NotBlank String origin,
        @NotBlank String frontendUrl,
        @Pattern(regexp = "[a-zA-Z0-9:._-]{1,100}") String namespace) {
    public PasskeySettings {
        if (rpId != null && origin != null && frontendUrl != null) {
            URI site = URI.create(origin), frontend = URI.create(frontendUrl);
            if (site.getHost() == null
                    || !rpId.equals(site.getHost())
                    || !origin.equals(frontendUrl)
                    || site.getRawUserInfo() != null
                    || site.getRawQuery() != null
                    || site.getRawFragment() != null
                    || (site.getRawPath() != null && !site.getRawPath().isEmpty())
                    || !("https".equals(site.getScheme())
                            || ("http".equals(site.getScheme()) && "localhost".equals(rpId)))
                    || frontend.getPort() > 65535) {
                throw new IllegalArgumentException("Passkeys require an explicit same-origin HTTPS site or localhost");
            }
        }
    }
}
