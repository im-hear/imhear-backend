package com.imhear.backend.domain.order.controller;

import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.order.dto.*;
import com.imhear.backend.domain.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/accounts/{accountId}")
@SecurityRequirement(name = "accessToken")
@ApiResponse(responseCode = "200", description = "모의 주문 준비 결과", useReturnTypeSchema = true)
@ApiResponse(responseCode = "400", description = "입력 형식을 확인해 주세요.", content = @Content)
@ApiResponse(responseCode = "401", description = "로그인이 필요합니다.", content = @Content)
@ApiResponse(responseCode = "403", description = "패스키 등록 또는 CSRF 토큰 확인이 필요합니다.", content = @Content)
@ApiResponse(responseCode = "404", description = "조회할 수 없는 계좌 또는 초안입니다.", content = @Content)
@ApiResponse(responseCode = "503", description = "모의계좌 연동 또는 저장소를 사용할 수 없습니다.", content = @Content)
public class OrderDraftController {
    private final OrderService orders;

    public OrderDraftController(OrderService orders) {
        this.orders = orders;
    }

    @GetMapping("/order-capacity")
    @Operation(summary = "종목별 모의 주문 가능 금액과 수량 조회", description = "지정가는 limitPrice를 원 단위로 입력하고 시장가는 생략합니다.")
    @ApiResponse(responseCode = "422", description = "주문 가격 범위 초과", content = @Content)
    @ApiResponse(responseCode = "502", description = "계좌 또는 증권사 응답 검증 실패", content = @Content)
    public ResponseEntity<OrderCapacity> capacity(
            @AuthenticationPrincipal MemberIdentity member,
            @PathVariable String accountId,
            @RequestParam @Pattern(regexp = "[0-9]{6}") String symbol,
            @RequestParam @Pattern(regexp = "BUY|SELL") String side,
            @RequestParam @Pattern(regexp = "LIMIT|MARKET") String orderType,
            @RequestParam(required = false) String limitPrice) {
        var terms = new OrderTerms(symbol, side, orderType, limitPrice);
        return privateResponse(orders.capacity(member.memberId(), accountId, terms));
    }

    @PostMapping(value = "/order-drafts", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "모의 주문 초안 생성",
            description = "X-CSRF-TOKEN과 요청별 UUID가 필요합니다. 동일 키와 내용은 같은 초안을 반환합니다. 주문 전송과 자산 예약은 하지 않습니다.")
    @ApiResponse(responseCode = "409", description = "같은 멱등 키에 다른 주문 내용", content = @Content)
    @ApiResponse(responseCode = "410", description = "만료된 초안", content = @Content)
    @ApiResponse(responseCode = "422", description = "주문 가능 수량 또는 가격 범위 초과", content = @Content)
    @ApiResponse(responseCode = "502", description = "계좌 또는 증권사 응답 검증 실패", content = @Content)
    public ResponseEntity<OrderDraft> create(
            @AuthenticationPrincipal MemberIdentity member,
            @PathVariable String accountId,
            @RequestHeader("Idempotency-Key")
                    @Parameter(description = "주문 의도별 UUID")
                    @Pattern(regexp = "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
                    String key,
            @Valid @RequestBody DraftRequest request) {
        var terms = new OrderTerms(request.symbol(), request.side(), request.orderType(), request.limitPrice());
        return privateResponse(orders.create(member.memberId(), accountId, key, terms, request.quantity()));
    }

    @GetMapping("/order-drafts/{draftId}")
    @Operation(summary = "본인 계좌의 모의 주문 초안 조회")
    @ApiResponse(responseCode = "410", description = "만료된 초안", content = @Content)
    public ResponseEntity<OrderDraft> draft(
            @AuthenticationPrincipal MemberIdentity member,
            @PathVariable String accountId,
            @PathVariable String draftId) {
        return privateResponse(orders.get(member.memberId(), accountId, draftId));
    }

    private static <T> ResponseEntity<T> privateResponse(T result) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
