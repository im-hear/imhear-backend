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

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class MemberRedisConfiguration {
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
