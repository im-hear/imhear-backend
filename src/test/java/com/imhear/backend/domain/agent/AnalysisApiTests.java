package com.imhear.backend.domain.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class AnalysisApiTests {
    static HttpServer server;
    static volatile int status;
    static volatile String reply;
    static volatile String requestBody;

    @Autowired
    MockMvc mvc;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/market/analysis", exchange -> {
            try (exchange) {
                var headers = exchange.getRequestHeaders();
                if (headers.containsKey("Upgrade")
                        || !"test-server-token".equals(headers.getFirst("Agent-Token"))
                        || headers.containsKey("Authorization")
                        || headers.containsKey("Cookie")) {
                    exchange.sendResponseHeaders(403, -1);
                    return;
                }
                requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        registry.add(
                "agent.base-url",
                () -> "http://127.0.0.1:" + server.getAddress().getPort());
        registry.add("agent.internal-token", () -> "test-server-token");
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    MockHttpServletRequestBuilder ask(String symbol) {
        return post("/api/v1/agent/market/analysis")
                .contentType("application/json")
                .content("""
{"symbol":"%s","query":"%s 한 달 주가 흐름"}
""".formatted(symbol, symbol));
    }

    @Test
    void requiresMemberAndValidInput() throws Exception {
        mvc.perform(ask("005930").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(ask("005930").header("Authorization", "Bearer test-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
        mvc.perform(ask("123456").with(jwt()).with(csrf())).andExpect(status().isBadRequest());
    }

    @Test
    void relaysVerifiedEvidenceAndRejectsMismatch() throws Exception {
        status = 200;
        reply =
                """
{"symbol":"005930","status":"SUCCESS","answer":"최근 30일","horizon":"recent","sourceRef":"live-kiwoom-paper:005930:DAY:2025-01-02:2025-01-31","asOf":"2025-01-31T09:00:00Z"}
""";
        mvc.perform(ask("005930").with(jwt()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("최근 30일"));
        assertThat(requestBody).contains("005930", "한 달").doesNotContain("test-server-token");
        mvc.perform(ask("000660").with(jwt()).with(csrf())).andExpect(status().isBadGateway());
        status = 504;
        mvc.perform(ask("005930").with(jwt()).with(csrf())).andExpect(status().isGatewayTimeout());
        status = 500;
        mvc.perform(ask("005930").with(jwt()).with(csrf()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("MARKET_AGENT_UNAVAILABLE"));
    }

    @Test
    void acceptsMarketOnlySymbolForAnalysis() throws Exception {
        status = 200;
        reply =
                """
{"symbol":"086280","status":"SUCCESS","answer":"최근 30일","horizon":"recent","sourceRef":"live-kiwoom-paper:086280:DAY:2025-01-02:2025-01-31","asOf":"2025-01-31T09:00:00Z"}
""";
        mvc.perform(ask("086280").with(jwt()).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.symbol").value("086280"));
        assertThat(requestBody).contains("086280", "한 달");
    }
}
