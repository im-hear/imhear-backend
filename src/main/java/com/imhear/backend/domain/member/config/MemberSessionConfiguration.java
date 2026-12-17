package com.imhear.backend.domain.member.config;

import com.imhear.backend.domain.member.repository.AuthRateLimiter;
import com.imhear.backend.domain.member.service.*;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.*;
import org.springframework.data.redis.connection.lettuce.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.data.redis.config.annotation.web.http.EnableRedisHttpSession;
import org.springframework.session.web.http.*;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
@EnableRedisHttpSession(
        maxInactiveIntervalInSeconds = 1800,
        redisNamespace = "${member.session-namespace:imhear:member}")
public class MemberSessionConfiguration {
    @Bean(destroyMethod = "destroy")
    LettuceConnectionFactory memberRedisConnectionFactory(MemberSettings settings) {
        var standalone = new RedisStandaloneConfiguration(settings.redisHost(), settings.redisPort());
        standalone.setDatabase(settings.redisDatabase());
        if (settings.redisPassword() != null && !settings.redisPassword().isBlank()) {
            standalone.setPassword(settings.redisPassword());
        }
        var client = LettuceClientConfiguration.builder()
                .commandTimeout(Duration.ofSeconds(2))
                .shutdownTimeout(Duration.ofMillis(100))
                .build();
        return new LettuceConnectionFactory(standalone, client);
    }

    @Bean
    CookieSerializer memberCookieSerializer(MemberSettings settings) {
        var serializer = new DefaultCookieSerializer();
        serializer.setCookieName("IMHEAR_SESSION");
        serializer.setCookiePath("/");
        serializer.setUseHttpOnlyCookie(true);
        serializer.setUseSecureCookie(settings.cookieSecure());
        serializer.setSameSite("Lax");
        serializer.setUseBase64Encoding(false);
        return serializer;
    }

    @Bean
    AuthRateLimiter authRateLimiter(
            RedisConnectionFactory factory,
            @Value("${member.rate-limit-namespace:imhear:auth:limits}") String namespace) {
        return new AuthRateLimiter(new StringRedisTemplate(factory), namespace);
    }

    @Bean
    AuthenticationService authenticationService(
            MemberService members,
            RegistrationService registrations,
            AuthRateLimiter limiter,
            PasswordEncoder passwords) {
        return new AuthenticationService(members, registrations, limiter, passwords);
    }
}
