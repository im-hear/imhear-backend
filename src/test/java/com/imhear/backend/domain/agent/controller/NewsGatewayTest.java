package com.imhear.backend.domain.agent.controller;

import static org.junit.jupiter.api.Assertions.*;

import com.imhear.backend.domain.agent.dto.AgentQuestion;
import com.imhear.backend.domain.agent.repository.AgentAnalysisClient;
import com.imhear.backend.domain.agent.service.AgentQuestionService;
import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.global.error.BusinessException;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class NewsGatewayTest {
    @Test
    void onlyVerifiedClaimsReachMembers() throws Exception {
        String template =
                """
            {"runId":"run","route":{"intent":"NEWS","symbol":"005930"},
             "news":{"runId":"run","status":"SUCCESS","symbol":"005930",
             "result":{"claims":[{"claim":"배당 관련 언급","evidence":[{
              "source":"opendart","documentId":"dart:20261222000001","version":"1","ordinal":0,
              "license":"OpenDART","publishedDate":"2026-12-22","collectedAt":"2026-12-22T03:00:00Z",
              "url":"https://dart.fss.or.kr/dsaf001/main.do?rcpNo=20261222000001","content":"private"
             }]}],"risks":[],"uncertainties":[]}}}
            """;
        var response = new AtomicReference<>(template);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/v1/questions", exchange -> {
            try (exchange) {
                byte[] bytes = response.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var client = new AgentAnalysisClient(
                    "http://127.0.0.1:" + server.getAddress().getPort(), "test");
            var controller = new AgentQuestionController(new AgentQuestionService(client));
            var q = new AgentQuestion("삼성전자 뉴스", "005930");
            assertThrows(BusinessException.class, () -> controller.answer(null, q));
            var json =
                    controller.answer(new MemberIdentity("user"), q).getBody().toString();
            assertTrue(json.contains("배당 관련 언급"));
            assertFalse(json.contains("private"));
            for (String invalid : new String[] {
                template.replace("dart.fss.or.kr", "invalid.test"),
                template.replaceFirst("run\"", "wrong\""),
                template.replace("2026-12-22", "bad")
            }) {
                response.set(invalid);
                assertEquals(
                        "AGENT_UNAVAILABLE",
                        assertThrows(BusinessException.class, () -> client.analyze(q))
                                .code());
            }
            response.set(
                    """
                {"runId":"run","route":{"intent":"NEWS","symbol":"005930"},
                 "news":{"runId":"run","status":"NO_DATA","symbol":"005930","result":null}}
                """);
            assertEquals(
                    "NO_DATA", client.analyze(q).path("news").path("status").asString());
        } finally {
            server.stop(0);
        }
    }
}
