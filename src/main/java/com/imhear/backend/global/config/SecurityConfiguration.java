package com.imhear.backend.global.config;

import com.imhear.backend.domain.member.controller.MemberApiError;
import jakarta.servlet.DispatcherType;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.*;
import org.springframework.security.web.context.*;
import org.springframework.security.web.csrf.*;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.web.cors.*;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class SecurityConfiguration {
    @Bean
    SecurityContextRepository memberSecurityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    CsrfTokenRepository memberCsrfTokenRepository() {
        return new HttpSessionCsrfTokenRepository();
    }

    @Bean
    SecurityFilterChain applicationSecurity(
            HttpSecurity http,
            SecurityProblemWriter errors,
            SecurityContextRepository contexts,
            CsrfTokenRepository tokens,
            @Value("${security.allowed-origins}") List<String> origins)
            throws Exception {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowCredentials(true);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Content-Type", "X-CSRF-TOKEN"));
        cors.setExposedHeaders(List.of("X-Trace-Id", "Retry-After"));
        var corsSource = new UrlBasedCorsConfigurationSource();
        corsSource.registerCorsConfiguration("/**", cors);
        return http.cors(config -> config.configurationSource(corsSource))
                .csrf(config -> config.csrfTokenRepository(tokens))
                .securityContext(config -> config.securityContextRepository(contexts))
                .requestCache(config -> config.requestCache(new NullRequestCache()))
                .formLogin(config -> config.disable())
                .httpBasic(config -> config.disable())
                .logout(config -> config.disable())
                .exceptionHandling(config -> config.authenticationEntryPoint((request, response, error) ->
                                errors.write(MemberApiError.AUTHENTICATION_REQUIRED, error, request, response))
                        .accessDeniedHandler((request, response, error) -> errors.write(
                                error instanceof CsrfException
                                        ? MemberApiError.CSRF_REJECTED
                                        : MemberApiError.ACCESS_DENIED,
                                error,
                                request,
                                response)))
                .authorizeHttpRequests(
                        config -> config.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.ASYNC)
                                .permitAll()
                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/quotes/**",
                                        "/api/v1/bars/**",
                                        "/api/v1/news",
                                        "/api/v1/disclosures",
                                        "/api/v1/companies",
                                        "/actuator/health",
                                        "/actuator/health/**",
                                        "/swagger-ui/**",
                                        "/swagger-ui.html",
                                        "/v3/api-docs/**",
                                        "/api/v1/auth/csrf")
                                .permitAll()
                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/auth/register",
                                        "/api/v1/auth/login",
                                        "/api/v1/auth/email-verifications",
                                        "/api/v1/auth/email-verifications/confirm")
                                .permitAll()
                                .anyRequest()
                                .authenticated())
                .build();
    }
}
