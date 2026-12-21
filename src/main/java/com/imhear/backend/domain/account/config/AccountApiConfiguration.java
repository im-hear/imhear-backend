package com.imhear.backend.domain.account.config;

import com.imhear.backend.domain.account.exception.AccountError;
import com.imhear.backend.global.error.ApiProblemCatalog;
import com.imhear.backend.global.error.ApiProblemType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;

@Configuration(proxyBeanMethods = false)
class AccountApiConfiguration {
    @Bean
    ApiProblemCatalog accountProblems() {
        return ApiProblemCatalog.of(
                new Problem(AccountError.INVALID_ORDER, HttpStatus.BAD_REQUEST, "모의주문 조건을 확인해 주세요."),
                new Problem(
                        AccountError.CAPACITY_EXCEEDED, HttpStatus.UNPROCESSABLE_CONTENT, "현재 주문 가능 금액이나 수량을 초과했어요."),
                new Problem(AccountError.EXPIRED, HttpStatus.GONE, "모의주문 전송 전에 검토 시간이 지났어요."),
                new Problem(
                        AccountError.PRICE_OUT_OF_RANGE,
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "지정가가 종목의 상한가 또는 하한가를 벗어났어요."),
                new Problem(AccountError.NOT_FOUND, HttpStatus.NOT_FOUND, "조회할 수 있는 모의계좌가 아니에요."),
                new Problem(AccountError.DISABLED, HttpStatus.SERVICE_UNAVAILABLE, "모의계좌 조회가 준비되지 않았어요."),
                new Problem(
                        AccountError.PROVIDER_UNAVAILABLE,
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "증권사에 연결할 수 없어요. 잠시 후 다시 확인해 주세요."),
                new Problem(AccountError.INVALID_RESPONSE, HttpStatus.BAD_GATEWAY, "증권사 응답을 확인할 수 없어요."),
                new Problem(AccountError.ACCOUNT_MISMATCH, HttpStatus.BAD_GATEWAY, "모의계좌 연결을 확인할 수 없어요."));
    }

    private record Problem(AccountError error, HttpStatus status, String detail) implements ApiProblemType {
        @Override
        public String code() {
            return error.code();
        }

        @Override
        public boolean retryable() {
            return error == AccountError.PROVIDER_UNAVAILABLE;
        }
    }
}
