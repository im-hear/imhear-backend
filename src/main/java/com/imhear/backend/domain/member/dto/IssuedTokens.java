package com.imhear.backend.domain.member.dto;

import com.imhear.backend.domain.member.domain.*;

public record IssuedTokens(AccessJwt access, RefreshHandle refresh, TokenGrant grant, MemberProfile member) {
    @Override
    public String toString() {
        return "IssuedTokens[redacted]";
    }
}
