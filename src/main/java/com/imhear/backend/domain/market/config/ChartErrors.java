package com.imhear.backend.domain.market.config;

import static com.imhear.backend.domain.market.exception.ChartError.*;

import com.imhear.backend.domain.market.exception.ChartError;
import com.imhear.backend.global.error.ApiProblemCatalog;
import com.imhear.backend.global.error.ApiProblemType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;

@Configuration(proxyBeanMethods = false)
class ChartErrors {
    private record Problem(ChartError reason, HttpStatus status, String detail) implements ApiProblemType {
        public String code() {
            return reason.code();
        }

        public boolean retryable() {
            return false;
        }
    }

    @Bean
    ApiProblemCatalog chartProblems() {
        return ApiProblemCatalog.of(
                new Problem(
                        CHART_RANGE_INVALID,
                        HttpStatus.BAD_REQUEST,
                        "조회 날짜와 기간을 확인해 주세요. 양 끝 날짜를 포함해 최대 3660일까지 조회할 수 있어요."),
                new Problem(CHART_SOURCE_DISABLED, HttpStatus.SERVICE_UNAVAILABLE, "현재 일봉 데이터를 제공하지 않아요."),
                new Problem(CHART_DATA_INVALID, HttpStatus.INTERNAL_SERVER_ERROR, "차트 원천 데이터를 확인하지 못했어요."));
    }
}
