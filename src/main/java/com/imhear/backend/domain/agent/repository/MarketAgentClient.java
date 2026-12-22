package com.imhear.backend.domain.agent.repository;

import com.imhear.backend.domain.agent.dto.*;
import com.imhear.backend.domain.agent.exception.AnalysisError;
import com.imhear.backend.global.error.BusinessException;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class MarketAgentClient {
    private final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(3))
            .build();
    private final URI endpoint;
    private final String token;
    private final ObjectMapper mapper;

    public MarketAgentClient(
            @Value("${agent.base-url:http://127.0.0.1:8000}") URI base,
            @Value("${agent.internal-token:}") String token,
            ObjectMapper mapper) {
        if (base.getHost() == null
                || base.getUserInfo() != null
                || base.getQuery() != null
                || base.getFragment() != null
                || !("http".equals(base.getScheme()) || "https".equals(base.getScheme())))
            throw new IllegalArgumentException("Invalid Agent URL");
        this.endpoint = base.resolve("/internal/v1/market/analysis");
        this.token = token;
        this.mapper = mapper;
    }

    public AnalysisReply analyze(AnalysisRequest input) {
        if (token.isBlank()) throw new BusinessException(AnalysisError.MARKET_AGENT_UNAVAILABLE);
        var request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(28))
                .header("Content-Type", "application/json")
                .header("Agent-Token", token)
                .POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(input)))
                .build();
        try {
            var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() == 504) throw new BusinessException(AnalysisError.AGENT_TIMEOUT);
            if (response.statusCode() != 200) throw new BusinessException(AnalysisError.MARKET_AGENT_UNAVAILABLE);
            var reply = mapper.readValue(response.body(), AnalysisReply.class);
            if (reply == null || !reply.matches(input.symbol()))
                throw new BusinessException(AnalysisError.AGENT_INVALID_RESPONSE);
            return reply;
        } catch (HttpTimeoutException e) {
            throw new BusinessException(AnalysisError.AGENT_TIMEOUT);
        } catch (tools.jackson.core.JacksonException e) {
            throw new BusinessException(AnalysisError.AGENT_INVALID_RESPONSE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(AnalysisError.MARKET_AGENT_UNAVAILABLE);
        } catch (IOException e) {
            throw new BusinessException(AnalysisError.MARKET_AGENT_UNAVAILABLE);
        }
    }
}
