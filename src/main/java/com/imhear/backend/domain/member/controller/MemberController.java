package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.dto.MemberProfile;
import com.imhear.backend.domain.member.service.MemberService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@SecurityRequirement(name = "memberSession")
@RestController
@RequestMapping("/api/v1/members")
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class MemberController {
    private final MemberService members;

    public MemberController(MemberService members) {
        this.members = members;
    }

    @GetMapping("/me")
    @Operation(summary = "현재 로그인 회원 조회")
    public ResponseEntity<MemberProfile> me(@AuthenticationPrincipal MemberIdentity identity) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(members.profile(identity.memberId()));
    }
}
