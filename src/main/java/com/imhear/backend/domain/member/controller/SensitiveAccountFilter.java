package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.service.EmailPasswordService;
import com.imhear.backend.global.config.SecurityProblemWriter;
import com.imhear.backend.global.error.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/** 계좌·주문 API의 공통 선행 조건. 실제 소유권과 거래 내용에 결합한 재인증은 각 API가 별도 검증한다. */
public final class SensitiveAccountFilter extends OncePerRequestFilter {
    // MVC와 같은 경로 해석을 사용해 계좌·주문 접근 조건을 일관되게 적용한다.
    private static final OrRequestMatcher PROTECTED_PATHS = new OrRequestMatcher(
            PathPatternRequestMatcher.pathPattern("/api/v1/accounts/**"),
            PathPatternRequestMatcher.pathPattern("/api/v1/orders/**"));
    // 승인 옵션과 실행은 서비스에서 초안별 일회성 인증을 검증한다. 나머지 쓰기는 차단한다.
    private static final String DRAFT = "/api/v1/accounts/{accountId}/order-drafts/{draftId}";
    private static final OrRequestMatcher PAPER_APPROVAL = new OrRequestMatcher(
            PathPatternRequestMatcher.pathPattern(HttpMethod.POST, DRAFT + "/approval/options"),
            PathPatternRequestMatcher.pathPattern(HttpMethod.POST, DRAFT + "/execute"));
    private static final PathPatternRequestMatcher CREATE_DRAFT =
            PathPatternRequestMatcher.pathPattern(HttpMethod.POST, "/api/v1/accounts/{accountId}/order-drafts");
    private final ObjectProvider<EmailPasswordService> members;
    private final SecurityProblemWriter errors;

    public SensitiveAccountFilter(ObjectProvider<EmailPasswordService> members, SecurityProblemWriter errors) {
        this.members = members;
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !PROTECTED_PATHS.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof MemberIdentity member)) {
            chain.doFilter(request, response);
            return;
        }
        var service = members.getIfAvailable();
        if (service == null) {
            errors.write(
                    MemberApiError.AUTH_NOT_ENABLED,
                    new BusinessException(com.imhear.backend.domain.member.exception.MemberError.AUTH_NOT_ENABLED),
                    request,
                    response);
            return;
        }
        try {
            if (!service.security(member.memberId()).passkeyRegistered()) {
                errors.write(MemberApiError.PASSKEY_REQUIRED, null, request, response);
                return;
            }
        } catch (BusinessException error) {
            errors.write(MemberApiError.MEMBER_NOT_ACTIVE, error, request, response);
            return;
        } catch (DataAccessException error) {
            errors.write(
                    DatabaseFailures.isTemporary(error)
                            ? ApiErrorCode.DEPENDENCY_UNAVAILABLE
                            : ApiErrorCode.INTERNAL_ERROR,
                    error,
                    request,
                    response);
            return;
        }

        if (!request.getMethod().equals("GET")
                && !request.getMethod().equals("HEAD")
                && !CREATE_DRAFT.matches(request)
                && !PAPER_APPROVAL.matches(request)) {
            errors.write(MemberApiError.PASSKEY_REAUTHENTICATION_REQUIRED, null, request, response);
            return;
        }
        chain.doFilter(request, response);
    }
}
