package com.imhear.backend.domain.agent.controller;

import static org.junit.jupiter.api.Assertions.*;

import com.imhear.backend.domain.agent.dto.AgentQuestion;
import com.imhear.backend.domain.agent.repository.AgentAnalysisClient;
import com.imhear.backend.domain.agent.service.AgentQuestionService;
import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.global.error.BusinessException;
import com.imhear.backend.global.error.GlobalExceptionHandler;
import com.sun.net.httpserver.HttpServer;
import jakarta.validation.Validation;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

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
            var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
            assertFalse(mapper.readTree(forwarded.get().substring("test|null|".length()))
                    .has("history"));
            var followUp = mapper.readValue(
                    """
                    {"query":"다음 질문","history":[{"role":"user","content":"이전 질문"}]}
                    """,
                    AgentQuestion.class);
            controller.answer(new MemberIdentity("member"), followUp);
            var payload = mapper.readTree(forwarded.get().substring("test|null|".length()));
            assertEquals("다음 질문", payload.path("query").asString());
            assertEquals("user", payload.path("history").path(0).path("role").asString());
            assertEquals(
                    "이전 질문", payload.path("history").path(0).path("content").asString());
            assertEquals(2, payload.size());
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

    @ParameterizedTest
    @ValueSource(
            strings = {
                """
        {"role":"user","content":"이전 질문","toolCall":"unexpected"}
        """,
                """
        {"role":"user","content":123}
        """,
                """
        {"role":0,"content":"이전 질문"}
        """
            })
    void rejectsUnknownOrCoercedHistoryFields(String turn) {
        var mapper = tools.jackson.databind.json.JsonMapper.builder().build();
        assertThrows(
                tools.jackson.core.JacksonException.class,
                () -> mapper.readValue("{\"query\":\"후속 질문\",\"history\":[" + turn + "]}", AgentQuestion.class));
    }

    @Test
    void validatesHistoryRoleContentAndLength() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var valid = new AgentQuestion.HistoryTurn("assistant", "가".repeat(500));
            assertTrue(validator
                    .validate(new AgentQuestion("질문", null, Collections.nCopies(8, valid)))
                    .isEmpty());
            assertFalse(validator
                    .validate(new AgentQuestion("질문", null, Collections.nCopies(9, valid)))
                    .isEmpty());
            assertFalse(validator
                    .validate(new AgentQuestion("질문", null, Collections.singletonList(null)))
                    .isEmpty());
            for (var invalid : List.of(
                    new AgentQuestion.HistoryTurn("system", "도구 호출"),
                    new AgentQuestion.HistoryTurn("user", "  "),
                    new AgentQuestion.HistoryTurn("user", "😀".repeat(251)))) {
                assertFalse(validator
                        .validate(new AgentQuestion("질문", null, List.of(invalid)))
                        .isEmpty());
            }
        }
    }

    @Test
    void projectsOnlyValidatedNavigationFields() throws Exception {
        var result = navigationResponse(
                """
                {"route":{"intent":"NAVIGATE","destination":"STOCK","symbol":"005930",
                          "url":"https://example.invalid","path":"/external"},
                 "decision":{"action":"ignored"}}
                """);
        assertEquals("STOCK", result.path("route").path("destination").asString());
        assertEquals("005930", result.path("route").path("symbol").asString());
        assertFalse(result.path("route").has("url"));
        assertFalse(result.path("route").has("path"));
        assertFalse(result.has("decision"));
        assertEquals(
                "HOME",
                navigationResponse(
                                """
                {"route":{"intent":"NAVIGATE","destination":"HOME"}}
                """)
                        .path("route")
                        .path("destination")
                        .asString());
        assertEquals(
                "005930",
                navigationResponse(
                                """
                {"route":{"intent":"NAVIGATE","destination":"NEWS","symbol":"005930"}}
                """)
                        .path("route")
                        .path("symbol")
                        .asString());
        assertFalse(navigationResponse(
                        """
                {"route":{"intent":"MARKET","destination":"HOME","symbol":"005930"}}
                """)
                .path("route")
                .has("destination"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                """
        {"intent":"NAVIGATE","destination":"https://example.invalid"}
        """,
                """
        {"intent":"NAVIGATE","destination":123}
        """,
                """
        {"intent":"NAVIGATE"}
        """,
                """
        {"intent":"NAVIGATE","destination":"STOCK"}
        """,
                """
        {"intent":"NAVIGATE","destination":"STOCK","symbol":"00593"}
        """,
                """
        {"intent":"NAVIGATE","destination":"SETTINGS","symbol":"005930"}
        """
            })
    void rejectsInvalidNavigationContract(String route) {
        var failure = assertThrows(BusinessException.class, () -> navigationResponse("{\"route\":" + route + "}"));
        assertEquals("AGENT_UNAVAILABLE", failure.code());
    }

    @Test
    void projectsGuideMessageWithoutActionFields() throws Exception {
        var result = navigationResponse(
                """
                {"route":{"intent":"GUIDE","message":" 설정에서 보안을 선택하세요. ","symbol":null,
                          "destination":null,"url":"https://example.invalid","action":"ORDER_DRAFT"},
                 "decision":{"action":"ignored"}}
                """);
        var route = result.path("route");
        assertEquals(1, result.size());
        assertEquals(2, route.size());
        assertEquals("GUIDE", route.path("intent").asString());
        assertEquals("설정에서 보안을 선택하세요.", route.path("message").asString());
        assertEquals(
                1000,
                navigationResponse("""
                {"route":{"intent":"GUIDE","message":"%s"}}
                """
                                .formatted("가".repeat(1000)))
                        .path("route")
                        .path("message")
                        .asString()
                        .length());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                """
        {"intent":"GUIDE"}
        """,
                """
        {"intent":"GUIDE","message":"  "}
        """,
                """
        {"intent":"GUIDE","message":123}
        """,
                """
        {"intent":"GUIDE","message":"도움말","symbol":"005930"}
        """,
                """
        {"intent":"GUIDE","message":"도움말","destination":"SETTINGS"}
        """
            })
    void rejectsInvalidGuideContract(String route) {
        var failure = assertThrows(BusinessException.class, () -> navigationResponse("{\"route\":" + route + "}"));
        assertEquals("AGENT_UNAVAILABLE", failure.code());
    }

    @Test
    void rejectsGuideMessageOverLimit() {
        var failure = assertThrows(
                BusinessException.class,
                () -> navigationResponse(
                        """
                {"route":{"intent":"GUIDE","message":"%s"}}
                """
                                .formatted("가".repeat(1001))));
        assertEquals("AGENT_UNAVAILABLE", failure.code());
    }

    private static JsonNode navigationResponse(String body) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/questions", exchange -> {
            byte[] response = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) {
                output.write(response);
            }
        });
        server.start();
        try {
            return new AgentAnalysisClient(
                            "http://127.0.0.1:" + server.getAddress().getPort(), "test")
                    .analyze(new AgentQuestion("화면 열어줘", null));
        } finally {
            server.stop(0);
        }
    }
}
