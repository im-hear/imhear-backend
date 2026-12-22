package com.imhear.backend.domain.order.controller;

import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.dto.PasskeyResponses;
import com.imhear.backend.domain.order.dto.Execution;
import com.imhear.backend.domain.order.exception.OrderError;
import com.imhear.backend.domain.order.service.PaperOrderService;
import com.imhear.backend.global.error.BusinessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/accounts/{accountId}")
@SecurityRequirement(name = "accessToken")
@ApiResponse(responseCode = "403", description = "패스키 등록 또는 보안 정보 확인 필요")
@ApiResponse(responseCode = "404", description = "본인 계좌 또는 주문 기록 없음")
public class PaperOrderController {
    private static final String DRAFT = "/order-drafts/{draftId}";
    private static final String KEY_HEADER = "Idempotency-Key";
    private static final String UUID_PATTERN = "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";
    private final PaperOrderService orders;

    public PaperOrderController(PaperOrderService orders) {
        this.orders = orders;
    }

    public record Approval(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String ceremonyId, @NotNull JsonNode credential) {
        @com.fasterxml.jackson.annotation.JsonAnySetter
        public void rejectExtra(String name, JsonNode value) {
            throw new IllegalArgumentException("Unexpected approval field");
        }

        @Override
        public String toString() {
            return "Approval[redacted]";
        }
    }

    @PostMapping(DRAFT + "/approval/options")
    @Operation(summary = "모의주문 초안 전용 패스키 인증 시작", description = "X-CSRF-TOKEN과 쿠키가 필요합니다.")
    public ResponseEntity<PasskeyResponses.Options> options(
            @AuthenticationPrincipal MemberIdentity user,
            @PathVariable String accountId,
            @PathVariable String draftId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.options(user, accountId, draftId));
    }

    @PostMapping(value = DRAFT + "/execute", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "패스키 확인 후 키움 모의주문 제출",
            parameters =
                    @Parameter(
                            name = KEY_HEADER,
                            in = ParameterIn.HEADER,
                            required = true,
                            description = "주문 실행 요청별 UUID. 같은 요청의 재시도에는 같은 키를 사용합니다.",
                            schema = @Schema(type = "string", format = "uuid", pattern = UUID_PATTERN)),
            description = "X-CSRF-TOKEN과 쿠키가 필요합니다. 같은 초안은 재전송하지 않습니다. ACCEPTED는 접수이며 체결은 별도입니다.")
    @ApiResponse(responseCode = "202", description = "처리 중 또는 결과 미확인. 실행 기록을 조회하세요.")
    @ApiResponse(responseCode = "400", description = "Idempotency-Key가 없거나 중복되었거나 요청 형식이 잘못되었습니다.")
    @ApiResponse(responseCode = "409", description = "실행 키 충돌(ORDER_IDEMPOTENCY_CONFLICT) 또는 계좌에 처리 중인 주문이 있습니다.")
    @ApiResponse(responseCode = "410", description = "초안이 만료되었습니다.")
    public ResponseEntity<Execution> execute(
            @AuthenticationPrincipal MemberIdentity user,
            @PathVariable String accountId,
            @PathVariable String draftId,
            HttpServletRequest request,
            @Valid @RequestBody Approval proof) {
        var headers = request.getHeaders(KEY_HEADER);
        if (!headers.hasMoreElements()) throw new BusinessException(OrderError.INVALID_INPUT);
        String key = headers.nextElement();
        if (headers.hasMoreElements()
                || !key.matches(UUID_PATTERN)
                || !proof.credential().isObject()) throw new BusinessException(OrderError.INVALID_INPUT);
        var result = orders.execute(user, accountId, draftId, key, proof.ceremonyId(), proof.credential());
        var pending = "SUBMITTING".equals(result.status()) || "UNKNOWN".equals(result.status());
        return ResponseEntity.status(pending ? HttpStatus.ACCEPTED : HttpStatus.OK)
                .cacheControl(CacheControl.noStore())
                .body(result);
    }

    @GetMapping("/pending-execution")
    @Operation(summary = "현재 계좌의 미확정 제출 기록 확인", description = "진행 중이거나 결과 미확인인 주문이 없으면 204를 반환합니다.")
    @ApiResponse(responseCode = "204", description = "미확정 제출 기록 없음")
    public ResponseEntity<Execution> pending(
            @AuthenticationPrincipal MemberIdentity user, @PathVariable String accountId) {
        return orders.pending(user, accountId)
                .map(row ->
                        ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(row))
                .orElseGet(() -> ResponseEntity.noContent()
                        .cacheControl(CacheControl.noStore())
                        .build());
    }

    @GetMapping(DRAFT + "/execution")
    @Operation(summary = "초안별 모의주문 제출 결과 조회", description = "서버에 저장한 제출 상태를 조회합니다. 초안 만료 후에도 조회할 수 있습니다.")
    public ResponseEntity<Execution> result(
            @AuthenticationPrincipal MemberIdentity user,
            @PathVariable String accountId,
            @PathVariable String draftId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(orders.result(user, accountId, draftId));
    }
}
