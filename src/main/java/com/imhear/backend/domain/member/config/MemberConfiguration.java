package com.imhear.backend.domain.member.config;

import com.imhear.backend.domain.member.controller.MemberApiError;
import com.imhear.backend.domain.member.repository.*;
import com.imhear.backend.domain.member.service.*;
import com.imhear.backend.global.error.ApiProblemCatalog;
import java.time.Clock;
import java.util.Properties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration(proxyBeanMethods = false)
public class MemberConfiguration {
    @Bean
    ApiProblemCatalog memberAuthProblems() {
        return ApiProblemCatalog.of(MemberApiError.values());
    }

    @Bean
    PasswordEncoder memberPasswords() {
        return new Argon2PasswordEncoder(16, 32, 1, 19456, 2);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "member.enabled", havingValue = "true")
    static class Enabled {
        @Bean
        MemberService memberService(
                MemberRepository members,
                EmailVerificationRepository verifications,
                EmailCredentialRepository credentials,
                Clock clock) {
            return new MemberService(members, verifications, credentials, clock);
        }

        @Bean
        JavaMailSender memberMailSender(MemberSettings settings) {
            var sender = new JavaMailSenderImpl();
            sender.setHost(settings.mailHost());
            sender.setPort(settings.mailPort());
            sender.setUsername(settings.mailUsername());
            sender.setPassword(settings.mailPassword());
            sender.setDefaultEncoding("UTF-8");
            var properties = new Properties();
            properties.setProperty(
                    "mail.smtp.auth", Boolean.toString(!settings.mailUsername().isBlank()));
            properties.setProperty("mail.smtp.starttls.enable", Boolean.toString(settings.mailStarttls()));
            properties.setProperty("mail.smtp.starttls.required", Boolean.toString(settings.mailStarttls()));
            properties.setProperty("mail.smtp.connectiontimeout", "3000");
            properties.setProperty("mail.smtp.timeout", "3000");
            properties.setProperty("mail.smtp.writetimeout", "3000");
            sender.setJavaMailProperties(properties);
            return sender;
        }

        @Bean
        VerificationMailSender verificationMailSender(JavaMailSender sender, MemberSettings settings) {
            return new VerificationMailSender(sender, settings.mailFrom());
        }

        @Bean
        RegistrationService registrationService(
                MemberService members, PasswordEncoder passwords, VerificationMailSender mail) {
            return new RegistrationService(members, passwords, mail);
        }
    }
}
