package com.imhear.backend.domain.member.service;

import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.repository.AuthRateLimiter;
import com.imhear.backend.global.error.BusinessException;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 인증 진입점마다 같은 이메일 정규화와 시도 제한 정책을 적용한다. */
public class AuthenticationService {
    private final MemberService members;
    private final RegistrationService registrations;
    private final AuthRateLimiter limits;
    private final PasswordEncoder passwords;
    private final String dummyHash;

    public AuthenticationService(
            MemberService members,
            RegistrationService registrations,
            AuthRateLimiter limits,
            PasswordEncoder passwords) {
        this.members = members;
        this.registrations = registrations;
        this.limits = limits;
        this.passwords = passwords;
        this.dummyHash = passwords.encode(VerificationTokens.create());
    }

    public void register(
            String email, String name, String password, boolean consent, String address, String browserProof) {
        email = normalizedEmail(email);
        limits.check("register", address, email);
        registrations.register(
                email, name.strip(), password, consent, VerificationTokens.hash("email-browser:" + browserProof));
    }

    public void resend(String email, String address, String browserProof) {
        email = normalizedEmail(email);
        limits.check("resend", address, email);
        registrations.resend(email, VerificationTokens.hash("email-browser:" + browserProof));
    }

    public void verify(String token, String password, String address, String browserProof) {
        limits.check("verify", address, null);
        registrations.verify(token, VerificationTokens.hash("email-browser:" + browserProof), password);
    }

    public MemberIdentity authenticate(String email, String password, String address) {
        email = normalizedEmail(email);
        limits.check("login", address, email);
        var credential = members.credential(email);
        boolean matches = passwords.matches(
                password, credential.map(PasswordCredential::passwordHash).orElse(dummyHash));
        if (!matches || credential.isEmpty() || !credential.get().active()) {
            throw new BusinessException(MemberError.AUTHENTICATION_FAILED);
        }
        return new MemberIdentity(credential.get().memberId());
    }

    public void checkCsrfRequest(String address) {
        limits.check("csrf", address, null);
    }

    private static String normalizedEmail(String value) {
        try {
            return EmailAddress.normalize(value);
        } catch (IllegalArgumentException error) {
            throw new BusinessException(MemberError.MEMBER_INPUT_INVALID, error);
        }
    }

    public void checkTokenRequest(String operation, String address) {
        limits.check(operation, address, null);
    }
}
