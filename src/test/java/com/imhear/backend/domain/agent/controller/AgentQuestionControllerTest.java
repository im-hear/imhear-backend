package com.imhear.backend.domain.agent.controller;

import static org.junit.jupiter.api.Assertions.*;

import com.imhear.backend.domain.agent.dto.AgentQuestion;
import com.imhear.backend.domain.agent.repository.AgentAnalysisClient;
import com.imhear.backend.domain.agent.service.AgentQuestionService;
import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.global.error.BusinessException;
import com.imhear.backend.global.error.GlobalExceptionHandler;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class AgentQuestionControllerTest {
    @Test
    void memberQuestionsAndMarketAnalysisRegisterTogether() {
        var catalogs = List.of(AgentQuestionController.agentProblems(), MarketAnalysisController.marketAgentProblems());
        assertDoesNotThrow(() -> new GlobalExceptionHandler(catalogs));
    }

    @Test
    void authenticatedQuestionTraversesSpringAndOnlyForwardsQuestionFields() throws Exception {
        var forwarded = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/questions", exchange -> {
            forwarded.set(exchange.getRequestHeaders().getFirst("Agent-Token") + "|"
                    + exchange.getRequestHeaders().getFirst("Authorization") + "|"
                    + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response =
                    """
                    {"route":{"intent":"MARKET","symbol":"005930","message":null},
                     "runId":"test","market":null,"news":null,"decision":null,"draftId":"ignored"}
                    """
                            .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) {
                output.write(response);
            }
        });
        server.start();
        try {
            var client = new AgentAnalysisClient(
                    "http://127.0.0.1:" + server.getAddress().getPort(), "test");
            var controller = new AgentQuestionController(new AgentQuestionService(client));
            var question = new AgentQuestion("현재가", "005930");
            assertThrows(BusinessException.class, () -> controller.answer(null, question));
            assertNull(forwarded.get());
            var response = controller.answer(new MemberIdentity("member"), question);
            assertEquals("no-store", response.getHeaders().getCacheControl());
            assertEquals(
                    "MARKET", response.getBody().path("route").path("intent").asString());
            assertFalse(response.getBody().has("draftId"));
            assertTrue(forwarded.get().startsWith("test|null|"));
            assertFalse(forwarded.get().contains("member"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void missingAgentConfigurationFailsClosed() {
        var client = new AgentAnalysisClient("", "");
        var failure = assertThrows(BusinessException.class, () -> client.analyze(new AgentQuestion("현재가", null)));
        assertEquals("AGENT_UNAVAILABLE", failure.code());
    }

    @Test
    void rejectsAccountFieldsAtQuestionBoundary() {
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        assertThrows(
                tools.jackson.core.JacksonException.class,
                () -> mapper.readValue(
                        """
                        {"query":"현재가","accountId":"unexpected"}
                        """,
                        AgentQuestion.class));
    }
}
