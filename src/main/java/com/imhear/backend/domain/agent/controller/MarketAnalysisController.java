package com.imhear.backend.domain.agent.controller;

import com.imhear.backend.domain.agent.dto.*;
import com.imhear.backend.domain.agent.exception.AnalysisError;
import com.imhear.backend.domain.agent.service.MarketAnalysisService;
import com.imhear.backend.global.error.*;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class MarketAnalysisController {
    private final MarketAnalysisService service;

    public MarketAnalysisController(MarketAnalysisService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/agent/market/analysis")
    @Operation(summary = "인증 회원의 기간별 시장 분석")
    public AnalysisReply analyze(@Valid @RequestBody AnalysisRequest request) {
        return service.analyze(request);
    }

    private record Problem(String code, HttpStatus status, String detail) implements ApiProblemType {
        public boolean retryable() {
            return false;
        }
    }

    @Bean
    static ApiProblemCatalog marketAgentProblems() {
        return ApiProblemCatalog.of(
                new Problem(AnalysisError.AGENT_TIMEOUT.code(), HttpStatus.GATEWAY_TIMEOUT, "시장 분석 시간이 초과됐어요."),
                new Problem(
                        AnalysisError.MARKET_AGENT_UNAVAILABLE.code(),
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "시장 분석을 이용할 수 없어요."),
                new Problem(
                        AnalysisError.AGENT_INVALID_RESPONSE.code(), HttpStatus.BAD_GATEWAY, "시장 분석 결과를 확인할 수 없어요."));
    }
}
