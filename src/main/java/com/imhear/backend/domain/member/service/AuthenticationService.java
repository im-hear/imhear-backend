package com.imhear.backend.domain.member.service;

import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.repository.AuthRateLimiter;
import com.imhear.backend.global.error.BusinessException;

/** 시도 제한 → 입력 정규화 → 회원 사용 사례 순서를 모든 인증 진입점에 적용한다. */
public class AuthenticationService {
    private final MemberService members;
    private final RegistrationService registrations;
    private final AuthRateLimiter limits;
    private final org.springframework.security.crypto.password.PasswordEncoder passwords;
    private final String dummyHash;

    public AuthenticationService(
            MemberService members,
            RegistrationService registrations,
            AuthRateLimiter limits,
            org.springframework.security.crypto.password.PasswordEncoder passwords) {
        this.members = members;
        this.registrations = registrations;
        this.limits = limits;
        this.passwords = passwords;
        this.dummyHash = passwords.encode(VerificationTokens.create());
    }

    public void register(
            String email, String name, String password, boolean consent, String address, String sessionId) {
        email = normalizedEmail(email);
        limits.check("register", address, email);
        registrations.register(email, name.strip(), password, consent, VerificationTokens.hash(sessionId));
    }

    public void resend(String email, String address, String sessionId) {
        email = normalizedEmail(email);
        limits.check("resend", address, email);
        registrations.resend(email, VerificationTokens.hash(sessionId));
    }

    public void verify(String token, String password, String address, String sessionId) {
        limits.check("verify", address, null);
        registrations.verify(token, VerificationTokens.hash(sessionId), password);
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
}
