package com.imhear.backend.domain.member.domain;

public record PasskeyState(
        Kind kind,
        String email,
        String memberId,
        String binding,
        String challenge,
        String displayName,
        boolean investmentConsent,
        String recoveryHash) {
    public enum Kind {
        MAIL_SIGNUP,
        MAIL_RECOVER,
        MAIL_PASSWORD_RESET,
        FLOW_SIGNUP,
        FLOW_RECOVER,
        FLOW_PASSWORD_RESET,
        REGISTER_SIGNUP,
        REGISTER_RECOVER,
        REGISTER_ADDITIONAL,
        RECOVERY_CODES,
        ORDER,
        LOGIN
    }

    @Override
    public String toString() {
        return "PasskeyState[redacted]";
    }
}
