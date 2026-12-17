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
            var logoutAll = paths == null ? null : paths.get("/api/v1/auth/logout-all");
            if (logoutAll != null && logoutAll.getPost() != null) {
                // OpenAPI의 security 배열은 OR다. 같은 객체에 넣어 Bearer와 CSRF의 AND를 표현한다.
                logoutAll
                        .getPost()
                        .setSecurity(List.of(
                                new SecurityRequirement().addList("accessToken").addList("csrf")));
            }
        };
    }
}
