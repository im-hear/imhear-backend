package com.imhear.backend.global.config;

import io.swagger.v3.oas.annotations.enums.*;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@SecurityScheme(
        name = "csrf",
        type = SecuritySchemeType.APIKEY,
        in = SecuritySchemeIn.HEADER,
        paramName = "X-CSRF-TOKEN")
@SecurityScheme(name = "accessToken", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class AuthenticationOpenApiConfiguration {
    @Bean
    OpenApiCustomizer tokenSecurityRequirements() {
        return api -> {
            var paths = api.getPaths();
            for (String path : List.of(
                    "/api/v1/auth/logout-all",
                    "/api/v1/agent/market/analysis",
                    "/api/v1/agent/questions",
                    "/api/v1/members/security/passkeys/options",
                    "/api/v1/members/security/passkeys/confirm",
                    "/api/v1/members/security/recovery-codes/options",
                    "/api/v1/members/security/recovery-codes/confirm")) {
                var operation = paths == null ? null : paths.get(path);
                if (operation != null && operation.getPost() != null)
                    operation
                            .getPost()
                            .setSecurity(List.of(new SecurityRequirement()
                                    .addList("accessToken")
                                    .addList("csrf")));
            }
            var state = paths == null ? null : paths.get("/api/v1/members/security/passkeys");
            if (state != null && state.getGet() != null)
                state.getGet().setSecurity(List.of(new SecurityRequirement().addList("accessToken")));
        };
    }
}
