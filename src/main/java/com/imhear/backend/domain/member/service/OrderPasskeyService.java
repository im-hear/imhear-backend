package com.imhear.backend.domain.member.service;

import com.imhear.backend.domain.member.config.PasskeySettings;
import com.imhear.backend.domain.member.domain.PasskeyState;
import com.imhear.backend.domain.member.domain.VerificationTokens;
import com.imhear.backend.domain.member.dto.PasskeyResponses;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.repository.AuthRateLimiter;
import com.imhear.backend.domain.member.repository.PasskeyStateStore;
import com.imhear.backend.global.error.BusinessException;
import java.time.Duration;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** 서버가 확정한 주문 조건과 현재 로그인 세션에만 유효한 일회용 재인증. */
public class OrderPasskeyService {
    private static final Duration TTL = Duration.ofSeconds(60);
    private static final String TYPE = "order";
    private final PasskeyStateStore states;
    private final PasskeyAccountService accounts;
    private final AuthRateLimiter limits;
    private final PasskeySettings settings;

    public OrderPasskeyService(
            PasskeyStateStore states,
            PasskeyAccountService accounts,
            AuthRateLimiter limits,
            PasskeySettings settings) {
        this.states = states;
        this.accounts = accounts;
        this.limits = limits;
        this.settings = settings;
    }

    public PasskeyResponses.Options options(String memberId, String sessionId, String action) {
        String binding = binding(memberId, sessionId, action);
        limits.checkOrderPasskey(memberId, false);
        var choices = accounts.credentialChoices(memberId);
        if (choices.isEmpty()) throw new BusinessException(MemberError.PASSKEY_VERIFICATION_FAILED);
        String id = VerificationTokens.create(), challenge = VerificationTokens.create();
        states.put(
                TYPE,
                id,
                new PasskeyState(PasskeyState.Kind.ORDER, "", memberId, binding, challenge, "", false, ""),
                TTL);
        return new PasskeyResponses.Options(
                id,
                Map.of(
                        "challenge",
                        challenge,
                        "rpId",
                        settings.rpId(),
                        "timeout",
                        TTL.toMillis(),
                        "allowCredentials",
                        choices,
                        "userVerification",
                        "required"));
    }

    public void verify(String memberId, String sessionId, String action, String ceremonyId, JsonNode credential) {
        String binding = binding(memberId, sessionId, action);
        limits.checkOrderPasskey(memberId, true);
        var state = states.consume(TYPE, ceremonyId, binding);
        if (state.kind() != PasskeyState.Kind.ORDER || !memberId.equals(state.memberId()))
            throw new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
        if (credential == null || !credential.isObject())
            throw new BusinessException(MemberError.PASSKEY_VERIFICATION_FAILED);
        accounts.verifyOrderCredential(memberId, credential.toString(), state.challenge());
    }

    private static String binding(String memberId, String sessionId, String action) {
        if (memberId == null
                || memberId.isBlank()
                || sessionId == null
                || sessionId.isBlank()
                || action == null
                || action.isBlank()) throw new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
        return VerificationTokens.hash(
                memberId.length() + ":" + memberId + sessionId.length() + ":" + sessionId + action);
    }
}
