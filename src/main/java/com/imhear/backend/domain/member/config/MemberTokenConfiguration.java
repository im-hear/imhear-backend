package com.imhear.backend.domain.member.config;

import com.imhear.backend.domain.member.repository.*;
import com.imhear.backend.domain.member.service.*;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.oauth2.jwt.*;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
@EnableConfigurationProperties(MemberTokenSettings.class)
public class MemberTokenConfiguration {
    @Bean
    MemberJwtKeys memberJwtKeys(MemberTokenSettings settings) {
        settings.policy();
        return MemberJwtKeys.load(settings);
    }

    @Bean
    JwtEncoder memberJwtEncoder(MemberJwtKeys keys) {
        return MemberJwtFactory.encoder(keys);
    }

    @Bean
    JwtDecoder memberJwtDecoder(MemberJwtKeys keys, MemberTokenSettings settings, Clock clock) {
        return MemberJwtFactory.decoder(keys, settings, clock);
    }

    @Bean
    RedisTokenGrantStore memberTokenGrants(RedisConnectionFactory connection, MemberTokenSettings settings) {
        return new RedisTokenGrantStore(new StringRedisTemplate(connection), settings.namespace());
    }

    @Bean
    AccessTokenIssuer memberAccessTokenIssuer(JwtEncoder encoder, Clock clock, MemberTokenSettings settings) {
        return new AccessTokenIssuer(
                encoder, clock, settings.policy(), settings.issuer(), settings.audience(), settings.keyId());
    }

    @Bean
    MemberTokenService memberTokenService(
            RedisTokenGrantStore grants,
            AccessTokenIssuer issuer,
            MemberService members,
            MemberTokenSettings settings) {
        return new MemberTokenService(grants, issuer, members, settings.policy());
    }
}
