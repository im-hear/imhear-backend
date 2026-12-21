package com.imhear.backend.domain.order.config;

import com.imhear.backend.domain.account.service.AccountService;
import com.imhear.backend.domain.order.exception.OrderError;
import com.imhear.backend.domain.order.repository.DraftStore;
import com.imhear.backend.domain.order.service.OrderService;
import com.imhear.backend.global.error.ApiProblemCatalog;
import com.imhear.backend.global.error.ApiProblemType;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;

@Configuration(proxyBeanMethods = false)
class OrderConfiguration {
    @Bean
    OrderService orderService(
            AccountService accounts,
            Optional<DraftStore> store,
            Clock clock,
            @Value("${order.draft-ttl:PT5M}") Duration ttl) {
        return new OrderService(accounts, store, clock, ttl);
    }

    @Bean
    ApiProblemCatalog orderDraftProblems() {
        return ApiProblemCatalog.of(
                new Problem(OrderError.INVALID_INPUT, HttpStatus.BAD_REQUEST, "종목, 주문 조건, 수량과 요청 키를 확인해 주세요."),
                new Problem(OrderError.DRAFT_NOT_FOUND, HttpStatus.NOT_FOUND, "주문 초안을 찾을 수 없어요."),
                new Problem(OrderError.IDEMPOTENCY_CONFLICT, HttpStatus.CONFLICT, "이미 다른 주문 조건에 사용된 요청 키예요."),
                new Problem(OrderError.DRAFT_EXPIRED, HttpStatus.GONE, "검토 시간이 지났어요. 주문 조건을 다시 확인해 주세요."),
                new Problem(OrderError.CAPACITY_EXCEEDED, HttpStatus.UNPROCESSABLE_CONTENT, "주문 가능 금액 또는 수량을 초과했어요."),
                new Problem(OrderError.EXECUTION_NOT_FOUND, HttpStatus.NOT_FOUND, "주문 실행 기록이 없어요."),
                new Problem(OrderError.EXECUTION_DISABLED, HttpStatus.SERVICE_UNAVAILABLE, "모의주문 전송이 꺼져 있어요."),
                new Problem(OrderError.ALREADY_CLAIMED, HttpStatus.CONFLICT, "이미 처리한 초안이에요. 실행 결과를 확인해 주세요."),
                new Problem(
                        OrderError.RESULT_UNCONFIRMED,
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "주문 결과를 확인할 수 없어요. 새 주문을 만들지 말고 기존 주문 상태를 조회해 주세요."),
                new Problem(OrderError.ACCOUNT_BUSY, HttpStatus.CONFLICT, "계좌에 처리 중이거나 결과를 확인해야 하는 주문이 있어요."),
                new Problem(
                        OrderError.PREFLIGHT_UNAVAILABLE,
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "증권사 사전 확인에 실패해 주문을 전송하지 않았어요. 실행 기록을 확인해 주세요."),
                new Problem(
                        OrderError.DRAFT_STORAGE_INCONSISTENT,
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "저장한 주문 초안을 확인할 수 없어요."),
                new Problem(OrderError.STORE_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE, "주문 초안 저장소를 사용할 수 없어요."));
    }

    private record Problem(OrderError error, HttpStatus status, String detail) implements ApiProblemType {
        @Override
        public String code() {
            return error.code();
        }

        @Override
        public boolean retryable() {
            return false;
        }
    }
}
