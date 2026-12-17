package com.imhear.backend.domain.member.domain;

import java.io.Serializable;
import java.security.Principal;

/** 세션에는 회원 식별자만 보관하고 비밀번호·영속 엔티티는 넣지 않는다. */
public record MemberIdentity(String memberId) implements Principal, Serializable {
    @Override
    public String getName() {
        return memberId;
    }
}
