package com.imhear.backend.domain.member.service;

import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.dto.*;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.repository.*;
import com.imhear.backend.global.error.BusinessException;
import java.util.UUID;

public class MemberTokenService {
    private final RedisTokenGrantStore grants;
    private final AccessTokenIssuer issuer;
    private final MemberService members;
    private final TokenTtlPolicy policy;

    public MemberTokenService(
            RedisTokenGrantStore grants, AccessTokenIssuer issuer, MemberService members, TokenTtlPolicy policy) {
        this.grants = grants;
        this.issuer = issuer;
        this.members = members;
        this.policy = policy;
    }

    public IssuedTokens login(MemberIdentity identity, String previousRefresh) {
        var member = members.profile(identity.memberId());
        logout(previousRefresh);
        var refresh = new RefreshHandle(identity.memberId(), UUID.randomUUID().toString(), VerificationTokens.create());
        var grant = grants.issue(refresh.memberId(), refresh.sessionId(), hash(refresh), policy);
        return new IssuedTokens(
                issuer.issue(refresh.memberId(), refresh.sessionId(), grant.absoluteExpiresAt()),
                refresh,
                grant,
                member);
    }

    public IssuedTokens refresh(String value) {
        var previous = parse(value);
        var next = new RefreshHandle(previous.memberId(), previous.sessionId(), VerificationTokens.create());
        var grant = grants.rotate(previous, hash(previous), hash(next), policy);
        MemberProfile member;
        try {
            member = members.profile(previous.memberId());
        } catch (BusinessException error) {
            if (error.code().equals("MEMBER_NOT_ACTIVE")) {
                grants.revokeAll(previous.memberId());
            }
            throw error;
        }
        return new IssuedTokens(
                issuer.issue(next.memberId(), next.sessionId(), grant.absoluteExpiresAt()), next, grant, member);
    }

    public void assertAccess(String memberId, String sessionId) {
        grants.assertActive(memberId, sessionId);
    }

    public void logout(String value) {
        if (value == null) {
            return;
        }
        RefreshHandle refresh;
        try {
            refresh = RefreshHandle.parse(value);
        } catch (IllegalArgumentException error) {
            return;
        }
        // 저장소의 실패까지 삼켜 로그아웃 성공으로 응답하지 않는다.
        grants.revoke(refresh, hash(refresh));
    }

    public void logoutAll(MemberIdentity identity) {
        grants.revokeAll(identity.memberId());
    }

    private static RefreshHandle parse(String value) {
        try {
            return RefreshHandle.parse(value);
        } catch (IllegalArgumentException error) {
            throw new BusinessException(MemberError.REFRESH_TOKEN_INVALID, error);
        }
    }

    private static String hash(RefreshHandle refresh) {
        return VerificationTokens.hash("refresh:" + refresh.value());
    }
}
