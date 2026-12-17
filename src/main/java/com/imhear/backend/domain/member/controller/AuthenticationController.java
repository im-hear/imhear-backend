package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.dto.*;
import com.imhear.backend.domain.member.service.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.*;

@SecurityRequirement(name = "csrf")
@RestController
@RequestMapping("/api/v1/auth")
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class AuthenticationController {
    private final AuthenticationService authentication;
    private final MemberService members;
    private final SecurityContextRepository contexts;
    private final CsrfTokenRepository tokens;

    public AuthenticationController(
            AuthenticationService authentication,
            MemberService members,
            SecurityContextRepository contexts,
            CsrfTokenRepository tokens) {
        this.authentication = authentication;
        this.members = members;
        this.contexts = contexts;
        this.tokens = tokens;
    }

    @PostMapping("/register")
    @Operation(summary = "이메일 회원가입 및 인증 메일 발송")
    public ResponseEntity<Void> register(
            @Valid @RequestBody MemberRequests.Register input, HttpServletRequest request) {
        authentication.register(
                input.email(),
                input.displayName(),
                input.password(),
                input.investmentProfileConsent(),
                request.getRemoteAddr(),
                request.getSession().getId());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/email-verifications")
    @Operation(summary = "인증 메일 재발급")
    public ResponseEntity<Void> resend(
            @Valid @RequestBody MemberRequests.EmailRequest input, HttpServletRequest request) {
        authentication.resend(
                input.email(), request.getRemoteAddr(), request.getSession().getId());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/email-verifications/confirm")
    @Operation(summary = "일회성 이메일 인증 코드 확인")
    public ResponseEntity<Void> verify(@Valid @RequestBody MemberRequests.Verify input, HttpServletRequest request) {
        authentication.verify(
                input.token(),
                input.password(),
                request.getRemoteAddr(),
                request.getSession().getId());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/login")
    @Operation(summary = "이메일 로그인 및 서버 세션 생성")
    public ResponseEntity<MemberProfile> login(
            @Valid @RequestBody MemberRequests.Login input, HttpServletRequest request, HttpServletResponse response) {
        var identity = authentication.authenticate(input.email(), input.password(), request.getRemoteAddr());
        var authenticatedToken = UsernamePasswordAuthenticationToken.authenticated(
                identity, null, List.of(new SimpleGrantedAuthority("ROLE_MEMBER")));
        new ChangeSessionIdAuthenticationStrategy().onAuthentication(authenticatedToken, request, response);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authenticatedToken);
        SecurityContextHolder.setContext(context);
        tokens.saveToken(null, request, response);
        contexts.saveContext(context, request, response);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(members.profile(identity.memberId()));
    }
}
