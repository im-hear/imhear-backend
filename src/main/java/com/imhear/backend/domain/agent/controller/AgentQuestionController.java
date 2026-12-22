package com.imhear.backend.domain.agent.controller;

import com.imhear.backend.domain.agent.dto.AgentQuestion;
import com.imhear.backend.domain.agent.service.AgentQuestionService;
import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.global.error.ApiProblemCatalog;
import com.imhear.backend.global.error.ApiProblemType;
import com.imhear.backend.global.error.BusinessException;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/agent/questions")
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class AgentQuestionController {
    private final AgentQuestionService questions;

    public AgentQuestionController(AgentQuestionService questions) {
        this.questions = questions;
    }

    @Bean
    static ApiProblemCatalog agentProblems() {
        return ApiProblemCatalog.of(Problem.values());
    }

    enum Problem implements ApiProblemType {
        AGENT_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "에이전트 응답을 받을 수 없어요."),
        AGENT_LOGIN_REQUIRED(HttpStatus.UNAUTHORIZED, "로그인 후 에이전트를 이용해 주세요.");

        private final HttpStatus status;
        private final String detail;

        Problem(HttpStatus status, String detail) {
            this.status = status;
            this.detail = detail;
        }

        public String code() {
            return name();
        }

        public HttpStatus status() {
            return status;
        }

        public String detail() {
            return detail;
        }

        public boolean retryable() {
            return this == AGENT_UNAVAILABLE;
        }
    }

    @PostMapping
    public ResponseEntity<JsonNode> answer(
            @AuthenticationPrincipal MemberIdentity member, @Valid @RequestBody AgentQuestion question) {
        if (member == null) throw new BusinessException(Problem.AGENT_LOGIN_REQUIRED::code);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(questions.answer(question));
    }
}
