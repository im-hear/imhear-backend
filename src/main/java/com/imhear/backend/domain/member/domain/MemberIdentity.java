package com.imhear.backend.domain.member.domain;

import java.io.Serializable;
import java.security.Principal;

/** 세션에는 회원 및 세션 식별자만 보관하고 비밀번호·영속 엔티티는 넣지 않는다. */
public record MemberIdentity(String memberId, @com.fasterxml.jackson.annotation.JsonIgnore String sessionId)
        implements Principal, Serializable {
    public MemberIdentity(String memberId) {
        this(memberId, null);
    }

    @Override
    public String toString() {
        return "MemberIdentity[redacted]";
    }

    @Override
    public String getName() {
        return memberId;
    }
}
