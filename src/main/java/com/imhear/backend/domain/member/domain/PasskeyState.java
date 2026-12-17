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
        FLOW_SIGNUP,
        FLOW_RECOVER,
        REGISTER_SIGNUP,
        REGISTER_RECOVER,
        RECOVERY_CODES,
        LOGIN
    }

    @Override
    public String toString() {
        return "PasskeyState[redacted]";
    }
}
