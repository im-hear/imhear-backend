package com.imhear.backend.domain.member.service;

import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.dto.*;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.repository.*;
import com.imhear.backend.global.error.BusinessException;
import org.springframework.security.crypto.password.PasswordEncoder;

public class EmailPasswordService {
    private final PasskeyStateStore states;
    private final PasswordAccountService accounts;
    private final MemberService members;
    private final PasswordEncoder passwords;
    private final AuthRateLimiter limits;
    private final String dummyHash;

    public EmailPasswordService(
            PasskeyStateStore states,
            PasswordAccountService accounts,
            MemberService members,
            PasswordEncoder passwords,
            AuthRateLimiter limits) {
        this.states = states;
        this.accounts = accounts;
        this.members = members;
        this.passwords = passwords;
        this.limits = limits;
        this.dummyHash = passwords.encode(VerificationTokens.create());
    }

    public IssuedTokens signup(String secret, PasswordRequests.Signup input, String previousRefresh, String address) {
        limits.check("verify", address, null);
        var state = states.read("flow", secret);
        confirmedTarget(state, PasskeyState.Kind.FLOW_SIGNUP, input.verificationId());
        // 중복 가입 거절은 확인 권한을 소모하지 않는다. 최종 중복 검사는 잠금·고유 제약으로 유지한다.
        accounts.validateSignup(state);
        String hash = passwords.encode(input.password());
        states.consume("flow", secret, input.verificationId());
        String name = input.displayName() == null || input.displayName().isBlank()
                ? "아임히어 회원"
                : input.displayName().strip();
        try {
            return accounts.signup(state, name, input.investmentProfileConsent(), hash, previousRefresh);
        } catch (org.springframework.dao.DataIntegrityViolationException error) {
            Throwable cause = error;
            for (int depth = 0; cause != null && depth < 16; depth++, cause = cause.getCause()) {
                if (cause instanceof org.hibernate.exception.ConstraintViolationException constraint
                        && ("uk_member_email".equalsIgnoreCase(constraint.getConstraintName())
                                || "members.uk_member_email".equalsIgnoreCase(constraint.getConstraintName())))
                    throw new BusinessException(MemberError.ACCOUNT_ALREADY_REGISTERED, error);
            }
            throw error;
        }
    }

    public IssuedTokens login(String email, String password, String previousRefresh, String address) {
        String normalized;
        try {
            normalized = EmailAddress.normalize(email);
        } catch (IllegalArgumentException error) {
            throw new BusinessException(MemberError.MEMBER_INPUT_INVALID, error);
        }
        limits.check("login", address, normalized);
        var credential = members.credential(normalized);
        boolean matches = passwords.matches(
                password, credential.map(PasswordCredential::passwordHash).orElse(dummyHash));
        if (!matches || credential.isEmpty() || !credential.get().active())
            throw new BusinessException(MemberError.AUTHENTICATION_FAILED);
        return accounts.login(credential.get(), previousRefresh);
    }

    public void reset(String secret, String verificationId, String password, String address) {
        limits.check("verify", address, null);
        var state = states.read("flow", secret);
        confirmedTarget(state, PasskeyState.Kind.FLOW_PASSWORD_RESET, verificationId);
        accounts.validateReset(state);
        String hash = passwords.encode(password);
        states.consume("flow", secret, verificationId);
        accounts.reset(state, hash);
    }

    public String registrationProof(String memberId, String password, String address) {
        limits.check("verify", address, null);
        String hash = accounts.passwordHash(memberId);
        boolean matches = passwords.matches(password, hash == null ? dummyHash : hash);
        if (!matches || hash == null) throw new BusinessException(MemberError.PASSWORD_REAUTHENTICATION_FAILED);
        return VerificationTokens.hash("password-version:" + hash);
    }

    public PasswordRequests.SecurityState security(String memberId) {
        return accounts.security(memberId);
    }

    private static void confirmedTarget(PasskeyState state, PasskeyState.Kind purpose, String verificationId) {
        // The public identifier binds the submitted screen to the HttpOnly proof's immutable target.
        if (state.kind() != purpose || !state.binding().equals(verificationId)) {
            throw new BusinessException(MemberError.EMAIL_VERIFICATION_CONTEXT_MISMATCH);
        }
    }
}
