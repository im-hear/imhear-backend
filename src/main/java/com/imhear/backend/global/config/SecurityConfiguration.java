package com.imhear.backend.global.config;

import com.imhear.backend.domain.member.controller.*;
import jakarta.servlet.DispatcherType;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.web.*;
import org.springframework.security.web.*;
import org.springframework.security.web.context.*;
import org.springframework.security.web.csrf.*;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.web.cors.*;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class SecurityConfiguration {
    @Bean
    CsrfTokenRepository memberCsrfTokenRepository(@Value("${member.cookie-secure:true}") boolean secure) {
        var repository = new CookieCsrfTokenRepository();
        repository.setCookieName(MemberTokenCookies.csrfName(secure));
        repository.setHeaderName("X-CSRF-TOKEN");
        repository.setCookiePath("/");
        repository.setCookieCustomizer(
                cookie -> cookie.httpOnly(true).secure(secure).sameSite("Strict"));
        return repository;
    }

    @Bean
    @ConditionalOnProperty(name = "member.enabled", havingValue = "false", matchIfMissing = true)
    JwtDecoder unavailableJwtDecoder() {
        return token -> {
            throw new BadJwtException("Authentication unavailable");
        };
    }

    @Bean
    SecurityFilterChain applicationSecurity(
            HttpSecurity http,
            SecurityProblemWriter errors,
            CsrfTokenRepository csrf,
            JwtDecoder decoder,
            MemberJwtAuthenticationConverter converter,
            org.springframework.beans.factory.ObjectProvider<
                            com.imhear.backend.domain.member.service.EmailPasswordService>
                    memberPasswords,
            @Value("${security.allowed-origins}") List<String> origins)
            throws Exception {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowCredentials(true);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Content-Type", "X-CSRF-TOKEN", "Authorization", "Idempotency-Key"));
        cors.setExposedHeaders(List.of("X-Trace-Id", "Retry-After", "WWW-Authenticate"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        AuthenticationEntryPoint entry = (request, response, error) -> {
            var problem = error instanceof MemberJwtAuthenticationConverter.Failure failure
                    ? failure.problem()
                    : request.getHeader("Authorization") == null
                            ? MemberApiError.AUTHENTICATION_REQUIRED
                            : MemberApiError.ACCESS_TOKEN_INVALID;
            if (problem.status().value() == 401) {
                response.setHeader("WWW-Authenticate", "Bearer");
            }
            errors.write(problem, error, request, response);
        };
        var bearer = new DefaultBearerTokenResolver();
        BearerTokenResolver resolver = request -> {
            String path =
                    request.getRequestURI().substring(request.getContextPath().length());
            if (path.startsWith("/api/v1/auth/") && !path.equals("/api/v1/auth/logout-all")) {
                return null;
            }
            String token = bearer.resolve(request);
            if (token != null && token.length() > 4096) {
                throw new org.springframework.security.oauth2.core.OAuth2AuthenticationException("invalid_token");
            }
            return token;
        };
        return http.cors(config -> config.configurationSource(source))
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(
                        config -> config.securityContextRepository(new RequestAttributeSecurityContextRepository()))
                .csrf(config -> config.csrfTokenRepository(csrf)
                        // Resource Server 기본 Bearer 예외를 제거해 쓰기 요청에는 항상 CSRF를 검증한다.
                        .withObjectPostProcessor(
                                new org.springframework.security.config.ObjectPostProcessor<CsrfFilter>() {
                                    @Override
                                    public <O extends CsrfFilter> O postProcess(O filter) {
                                        filter.setRequireCsrfProtectionMatcher(CsrfFilter.DEFAULT_CSRF_MATCHER);
                                        return filter;
                                    }
                                }))
                .requestCache(config -> config.requestCache(new NullRequestCache()))
                .formLogin(config -> config.disable())
                .httpBasic(config -> config.disable())
                .logout(config -> config.disable())
                .oauth2ResourceServer(config -> config.bearerTokenResolver(resolver)
                        .authenticationEntryPoint(entry)
                        .accessDeniedHandler((request, response, error) ->
                                errors.write(MemberApiError.ACCESS_DENIED, error, request, response))
                        .jwt(jwt -> jwt.decoder(decoder).jwtAuthenticationConverter(converter)))
                .exceptionHandling(config -> config.authenticationEntryPoint(entry)
                        .accessDeniedHandler((request, response, error) -> errors.write(
                                error instanceof CsrfException
                                        ? MemberApiError.CSRF_REJECTED
                                        : MemberApiError.ACCESS_DENIED,
                                error,
                                request,
                                response)))
                .addFilterAfter(
                        new SensitiveAccountFilter(memberPasswords, errors),
                        org.springframework.security.oauth2.server.resource.web.authentication
                                .BearerTokenAuthenticationFilter.class)
                .authorizeHttpRequests(
                        config -> config.dispatcherTypeMatchers(DispatcherType.ERROR, DispatcherType.ASYNC)
                                .permitAll()
                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/market/ranking",
                                        "/api/v1/market/indices",
                                        "/api/v1/quotes/**",
                                        "/api/v1/bars/**",
                                        "/api/v1/charts/*",
                                        "/api/v1/news",
                                        "/api/v1/disclosures",
                                        "/api/v1/companies",
                                        "/actuator/health",
                                        "/actuator/health/**",
                                        "/swagger-ui/**",
                                        "/swagger-ui.html",
                                        "/v3/api-docs/**",
                                        "/api/v1/auth/csrf",
                                        "/api/v1/auth/passkeys/flow")
                                .permitAll()
                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/auth/password/signup",
                                        "/api/v1/auth/password/login",
                                        "/api/v1/auth/password/reset",
                                        "/api/v1/auth/passkeys/email",
                                        "/api/v1/auth/passkeys/email/confirm",
                                        "/api/v1/auth/passkeys/signup/options",
                                        "/api/v1/auth/passkeys/recover/options",
                                        "/api/v1/auth/passkeys/register",
                                        "/api/v1/auth/passkeys/login/options",
                                        "/api/v1/auth/passkeys/login",
                                        "/api/v1/auth/register",
                                        "/api/v1/auth/login",
                                        "/api/v1/auth/refresh",
                                        "/api/v1/auth/logout",
                                        "/api/v1/auth/email-verifications",
                                        "/api/v1/auth/email-verifications/confirm")
                                .permitAll()
                                .anyRequest()
                                .authenticated())
                .build();
    }
}
