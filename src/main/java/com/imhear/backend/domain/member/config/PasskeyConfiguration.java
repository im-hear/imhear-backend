package com.imhear.backend.domain.member.config;

import com.imhear.backend.domain.member.repository.*;
import com.imhear.backend.domain.member.service.*;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(
        name = {"member.enabled", "member.passkeys.enabled"},
        havingValue = "true")
@EnableConfigurationProperties(PasskeySettings.class)
public class PasskeyConfiguration {
    public PasskeyConfiguration(Environment environment) {
        if (environment.getProperty("member.password-enabled", Boolean.class, false))
            throw new IllegalArgumentException(
                    "Legacy registration API and confirmed-email registration cannot be enabled together");
    }

    @Bean
    PasskeyVerifier passkeyVerifier(PasskeySettings settings) {
        return new PasskeyVerifier(settings);
    }

    @Bean
    PasskeyStateStore passkeyStateStore(RedisConnectionFactory redis, ObjectMapper json, PasskeySettings settings) {
        return new PasskeyStateStore(new StringRedisTemplate(redis), json, settings);
    }

    @Bean
    PasskeyMailSender passkeyMailSender(JavaMailSender sender, MemberSettings mail, PasskeySettings settings) {
        return new PasskeyMailSender(sender, mail, settings);
    }

    @Bean
    PasskeyAccountService passkeyAccountService(
            MemberRepository members,
            PasskeyCredentialRepository credentials,
            RecoveryCodeRepository codes,
            EmailCredentialRepository passwords,
            MemberTokenService tokens,
            PasskeyVerifier verifier,
            Clock clock) {
        return new PasskeyAccountService(members, credentials, codes, passwords, tokens, verifier, clock);
    }

    @Bean
    PasskeyService passkeyService(
            PasskeyStateStore states,
            PasskeyAccountService accounts,
            PasskeyVerifier verifier,
            PasskeyMailSender mail,
            AuthRateLimiter limits,
            PasskeySettings settings) {
        return new PasskeyService(states, accounts, verifier, mail, limits, settings);
    }

    @Bean
    OrderPasskeyService orderPasskeyService(
            PasskeyStateStore states,
            PasskeyAccountService accounts,
            AuthRateLimiter limits,
            PasskeySettings settings) {
        return new OrderPasskeyService(states, accounts, limits, settings);
    }

    @Bean
    PasswordAccountService passwordAccountService(
            MemberRepository members,
            EmailCredentialRepository passwords,
            PasskeyCredentialRepository passkeys,
            MemberTokenService tokens,
            Clock clock) {
        return new PasswordAccountService(members, passwords, passkeys, tokens, clock);
    }

    @Bean
    EmailPasswordService emailPasswordService(
            PasskeyStateStore states,
            PasswordAccountService accounts,
            MemberService members,
            org.springframework.security.crypto.password.PasswordEncoder encoder,
            AuthRateLimiter limits) {
        return new EmailPasswordService(states, accounts, members, encoder, limits);
    }
}
