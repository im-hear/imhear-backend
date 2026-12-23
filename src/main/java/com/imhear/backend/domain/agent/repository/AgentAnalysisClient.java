package com.imhear.backend.domain.agent.repository;

import com.imhear.backend.domain.agent.dto.AgentQuestion;
import com.imhear.backend.global.error.BusinessException;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class AgentAnalysisClient {
    private static final int LIMIT = 256 * 1024;
    private static final int GUIDE_MESSAGE_LIMIT = 1000;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> INTENTS =
            Set.of("MARKET", "NEWS", "ANALYSIS", "DECISION", "ORDER_DRAFT", "ANALYZED_DRAFT", "NAVIGATE", "GUIDE");

    private enum Destination {
        HOME,
        SEARCH,
        WATCHLIST,
        STOCK,
        ASSETS,
        ORDERS,
        NEWS,
        DISCLOSURES,
        NOTIFICATIONS,
        PROFILE,
        SETTINGS,
        SECURITY,
        LOGIN,
        SIGNUP,
        RECOVER
    }

    private final URI endpoint;
    private final String token;

    public AgentAnalysisClient(
            @Value("${agent.internal-base-url:}") String baseUrl, @Value("${agent.internal-token:}") String token) {
        this.token = token;
        if (baseUrl.isBlank()) {
            endpoint = null;
            return;
        }
        URI root = URI.create(baseUrl);
        if (!(("https".equals(root.getScheme()) || "http".equals(root.getScheme()))
                && root.getHost() != null
                && root.getUserInfo() == null
                && root.getQuery() == null
                && root.getFragment() == null
                && (root.getPath().isEmpty() || root.getPath().equals("/")))) {
            throw new IllegalArgumentException("Expected a trusted agent service origin");
        }
        endpoint = root.resolve("/internal/v1/questions");
    }

    public JsonNode analyze(AgentQuestion question) {
        if (endpoint == null || token.isBlank()) throw unavailable(null);
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) endpoint.toURL().openConnection();
            connection.setConnectTimeout(1500);
            connection.setReadTimeout(25000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Agent-Token", token);
            connection.setDoOutput(true);
            var payload = new LinkedHashMap<String, Object>();
            payload.put("query", question.query());
            if (question.symbol() != null) payload.put("symbol", question.symbol());
            if (question.history() != null) payload.put("history", question.history());
            try (var output = connection.getOutputStream()) {
                output.write(JSON.writeValueAsBytes(payload));
            }
            if (connection.getResponseCode() != 200) throw unavailable(null);
            try (var input = connection.getInputStream()) {
                byte[] bytes = input.readNBytes(LIMIT + 1);
                if (bytes.length > LIMIT) throw unavailable(null);
                JsonNode value = JSON.readTree(bytes);
                return validate(value, question);
            }
        } catch (IOException | tools.jackson.core.JacksonException ex) {
            throw unavailable(ex);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private JsonNode validate(JsonNode value, AgentQuestion question) {
        if (value == null || !value.isObject()) throw unavailable(null);
        var route = value.path("route");
        if (!route.isObject()) throw unavailable(null);
        var intent = route.path("intent");
        if (intent.isString() && "GUIDE".equals(intent.asString())) return projectGuide(route);
        var symbol = route.path("symbol");
        boolean navigation = intent.isString() && "NAVIGATE".equals(intent.asString());
        boolean symbolAbsent = symbol.isNull() || (navigation && symbol.isMissingNode());
        if ((!intent.isNull() && !(intent.isString() && INTENTS.contains(intent.asString())))
                || (!symbolAbsent && !(symbol.isString() && symbol.asString().matches("[0-9]{6}")))
                || (question.symbol() != null
                        && !symbolAbsent
                        && !question.symbol().equals(symbol.asString()))) {
            throw unavailable(null);
        }
        var projection = JSON.createObjectNode();
        var safeRoute = projection.putObject("route");
        for (String field : Set.of("intent", "symbol", "message")) {
            var item = route.get(field);
            if (item != null && (item.isNull() || item.isString())) safeRoute.set(field, item);
        }
        if (navigation) {
            var target = route.path("destination");
            if (!target.isString()) throw unavailable(null);
            Destination destination;
            try {
                destination = Destination.valueOf(target.asString());
            } catch (IllegalArgumentException ex) {
                throw unavailable(null);
            }
            if (destination == Destination.STOCK
                    ? symbolAbsent
                    : !symbolAbsent && destination != Destination.NEWS && destination != Destination.DISCLOSURES) {
                throw unavailable(null);
            }
            safeRoute.put("destination", destination.name());
            return projection;
        }
        for (String field : Set.of("runId", "market", "decision")) {
            var item = value.get(field);
            if (item != null) projection.set(field, item);
        }
        if (intent.isString() && Set.of("NEWS", "ANALYSIS", "DECISION").contains(intent.asString())) {
            try {
                projection.set("news", NewsProjection.project(JSON, value));
            } catch (IllegalArgumentException | java.time.DateTimeException ex) {
                throw unavailable(ex);
            }
        }
        return projection;
    }

    private static JsonNode projectGuide(JsonNode route) {
        for (String field : Set.of("symbol", "destination")) {
            var value = route.get(field);
            if (value != null && !value.isNull()) throw unavailable(null);
        }
        var message = route.path("message");
        if (!message.isString()) throw unavailable(null);
        String content = message.asString();
        if (content.length() > GUIDE_MESSAGE_LIMIT || content.isBlank()) throw unavailable(null);
        var projection = JSON.createObjectNode();
        projection.putObject("route").put("intent", "GUIDE").put("message", content.strip());
        return projection;
    }

    private static BusinessException unavailable(Throwable cause) {
        return new BusinessException(() -> "AGENT_UNAVAILABLE", cause);
    }
}
