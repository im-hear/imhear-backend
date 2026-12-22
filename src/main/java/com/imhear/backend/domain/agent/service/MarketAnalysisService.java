package com.imhear.backend.domain.agent.service;

import com.imhear.backend.domain.agent.dto.*;
import com.imhear.backend.domain.agent.exception.AnalysisError;
import com.imhear.backend.domain.agent.repository.MarketAgentClient;
import com.imhear.backend.global.error.BusinessException;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;

@Service
public class MarketAnalysisService {
    private final MarketAgentClient client;
    // Leave capacity for the agent's quote and chart callbacks.
    private final Semaphore slots = new Semaphore(4);

    public MarketAnalysisService(MarketAgentClient client) {
        this.client = client;
    }

    public AnalysisReply analyze(AnalysisRequest request) {
        if (!slots.tryAcquire()) throw new BusinessException(AnalysisError.MARKET_AGENT_UNAVAILABLE);
        try {
            return client.analyze(request);
        } finally {
            slots.release();
        }
    }
}
