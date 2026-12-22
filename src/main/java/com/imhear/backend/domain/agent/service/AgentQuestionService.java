package com.imhear.backend.domain.agent.service;

import com.imhear.backend.domain.agent.dto.AgentQuestion;
import com.imhear.backend.domain.agent.repository.AgentAnalysisClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

@Service
public class AgentQuestionService {
    private final AgentAnalysisClient analysis;

    public AgentQuestionService(AgentAnalysisClient analysis) {
        this.analysis = analysis;
    }

    public JsonNode answer(AgentQuestion question) {
        return analysis.analyze(question);
    }
}
