package com.imhear.backend.domain.account.controller;

import com.imhear.backend.domain.account.dto.AccountBalance;
import com.imhear.backend.domain.account.dto.AccountHoldings;
import com.imhear.backend.domain.account.dto.AccountSummary;
import com.imhear.backend.domain.account.dto.PaperOrderHistory;
import com.imhear.backend.domain.account.service.AccountService;
import com.imhear.backend.domain.member.domain.MemberIdentity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/accounts")
@SecurityRequirement(name = "accessToken")
@ApiResponse(responseCode = "200", description = "현재 회원의 모의계좌 조회 결과", useReturnTypeSchema = true)
@ApiResponse(responseCode = "401", description = "유효한 회원 로그인이 필요합니다.", content = @Content)
@ApiResponse(responseCode = "403", description = "패스키 등록이 필요합니다.", content = @Content)
@ApiResponse(responseCode = "503", description = "계좌 조회가 비활성화되었거나 연결할 수 없습니다.", content = @Content)
public class AccountController {
    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    @Operation(summary = "현재 회원에게 연결된 키움 모의계좌 목록")
    public ResponseEntity<List<AccountSummary>> list(@AuthenticationPrincipal MemberIdentity member) {
        return privateResponse(accounts.accounts(member.memberId()));
    }

    @GetMapping("/{accountId}/balance")
    @Operation(summary = "키움 모의계좌 예수금과 자산평가금액 조회", description = "목록의 accountId를 사용합니다. 금액은 원화 문자열입니다.")
    @ApiResponse(responseCode = "404", description = "조회할 수 없는 계좌입니다.", content = @Content)
    @ApiResponse(responseCode = "502", description = "계좌 식별 또는 증권사 응답 검증 실패", content = @Content)
    public ResponseEntity<AccountBalance> balance(
            @AuthenticationPrincipal MemberIdentity member, @PathVariable String accountId) {
        return privateResponse(accounts.balance(member.memberId(), accountId));
    }

    @GetMapping("/{accountId}/holdings")
    @Operation(summary = "키움 모의계좌 보유 종목 조회", description = "목록의 accountId를 사용합니다. 보유 종목이 없으면 빈 목록을 반환합니다.")
    @ApiResponse(responseCode = "404", description = "조회할 수 없는 계좌입니다.", content = @Content)
    @ApiResponse(responseCode = "502", description = "계좌 식별 또는 증권사 응답 검증 실패", content = @Content)
    public ResponseEntity<AccountHoldings> holdings(
            @AuthenticationPrincipal MemberIdentity member, @PathVariable String accountId) {
        return privateResponse(accounts.holdings(member.memberId(), accountId));
    }

    @GetMapping("/{accountId}/orders")
    @Operation(summary = "키움 모의계좌 당일 KRX 주문 내역 조회", description = "한국 시간 기준 오늘의 주문 내역을 조회합니다. 주문이 없으면 orders는 빈 목록입니다.")
    @ApiResponse(responseCode = "404", description = "조회할 수 없는 계좌입니다.", content = @Content)
    @ApiResponse(responseCode = "502", description = "계좌 식별 또는 증권사 응답 검증 실패", content = @Content)
    public ResponseEntity<PaperOrderHistory> orders(
            @AuthenticationPrincipal MemberIdentity member, @PathVariable String accountId) {
        return privateResponse(accounts.orders(member.memberId(), accountId));
    }

    private static <T> ResponseEntity<T> privateResponse(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
