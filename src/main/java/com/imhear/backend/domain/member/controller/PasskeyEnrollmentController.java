package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.dto.*;
import com.imhear.backend.domain.member.service.*;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/v1/members/security/passkeys")
@ConditionalOnProperty(
        name = {"member.enabled", "member.passkeys.enabled"},
        havingValue = "true")
public class PasskeyEnrollmentController {
    private final EmailPasswordService passwords;
    private final PasskeyService passkeys;
    private final MemberTokenCookies cookies;
    private final ObjectMapper json;

    public PasskeyEnrollmentController(
            EmailPasswordService passwords, PasskeyService passkeys, MemberTokenCookies cookies, ObjectMapper json) {
        this.passwords = passwords;
        this.passkeys = passkeys;
        this.cookies = cookies;
        this.json = json;
    }

    @GetMapping
    @Operation(summary = "현재 회원의 비밀번호·간편인증 등록 상태")
    public ResponseEntity<PasswordRequests.SecurityState> state(@AuthenticationPrincipal MemberIdentity member) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(passwords.security(member.memberId()));
    }

    @PostMapping("/options")
    @Operation(summary = "현재 비밀번호 재확인 후 첫 패스키 선택 등록 옵션")
    public ResponseEntity<PasskeyResponses.Options> options(
            @AuthenticationPrincipal MemberIdentity member,
            @Valid @RequestBody PasswordRequests.Proof input,
            HttpServletRequest request) {
        var proof = passwords.registrationProof(member.memberId(), input.password(), request.getRemoteAddr());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(passkeys.enrollmentOptions(
                        member.memberId(), cookies.browserProof(request), proof, request.getRemoteAddr()));
    }

    @PostMapping("/confirm")
    @Operation(summary = "기기 인증으로 첫 패스키 등록·이전 로그인 폐기 (복구 코드 발급 안 함)")
    public ResponseEntity<TokenResponse> confirm(
            @AuthenticationPrincipal MemberIdentity member,
            @Valid @RequestBody PasskeyRequests.Finish input,
            HttpServletRequest request,
            HttpServletResponse response) {
        var issued = passkeys.attach(
                member.memberId(),
                cookies.browserProof(request),
                input.ceremonyId(),
                json.writeValueAsString(input.credential()),
                cookies.refresh(request),
                request.getRemoteAddr());
        cookies.write(issued, response);
        cookies.clearCsrf(request, response);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(TokenResponse.from(issued));
    }
}
