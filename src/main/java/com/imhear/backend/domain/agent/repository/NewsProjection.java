package com.imhear.backend.domain.agent.repository;

import java.net.URI;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Only grounded claims and attributed public links may leave the internal news workflow. */
final class NewsProjection {
    private NewsProjection() {}

    static ObjectNode project(JsonMapper mapper, JsonNode value) {
        var news = value.path("news");
        var symbol = required(news, "symbol");
        if (!symbol.equals(required(value.path("route"), "symbol"))
                || !required(news, "runId").equals(required(value, "runId"))) {
            throw new IllegalArgumentException();
        }
        var output = mapper.createObjectNode();
        output.put("symbol", symbol);
        String status = required(news, "status");
        output.put("status", status);
        if (!status.equals("SUCCESS")) {
            if (!Set.of("NO_DATA", "INSUFFICIENT_EVIDENCE", "NEEDS_INPUT", "FAILED", "BLOCKED", "STOPPED")
                            .contains(status)
                    || news.hasNonNull("result")) throw new IllegalArgumentException();
            return output;
        }
        var result = news.path("result");
        var claims = result.path("claims");
        if (!claims.isArray() || claims.size() < 1 || claims.size() > 3) throw new IllegalArgumentException();
        var safe = output.putObject("result");
        var projected = safe.putArray("claims");
        for (var claim : claims) {
            var item = projected.addObject();
            item.put("claim", required(claim, "claim"));
            var refs = claim.path("evidence");
            if (!refs.isArray() || refs.size() != 1) throw new IllegalArgumentException();
            reference(item.putArray("evidence").addObject(), refs.get(0));
        }
        for (String key : Set.of("risks", "uncertainties")) {
            var values = result.path(key);
            if (!values.isArray() || values.size() > 5) throw new IllegalArgumentException();
            var items = safe.putArray(key);
            for (var text : values) {
                if (!text.isString() || text.asString().length() > 500) throw new IllegalArgumentException();
                items.add(text.asString());
            }
        }
        return output;
    }

    private static void reference(ObjectNode output, JsonNode ref) {
        String source = required(ref, "source");
        String id = required(ref, "documentId");
        String link = required(ref, "url");
        URI url = URI.create(link);
        boolean valid =
                switch (source) {
                    case "opendart" -> id.matches("dart:[0-9]{14}")
                            && link.equals("https://dart.fss.or.kr/dsaf001/main.do?rcpNo=" + id.substring(5));
                    case "wikinews" -> id.matches("wikinews:[a-z0-9-]{1,100}")
                            && "https".equals(url.getScheme())
                            && url.getHost() != null
                            && Set.of("ko.wikinews.org", "en.wikinews.org").contains(url.getHost())
                            && url.getUserInfo() == null
                            && (url.getPort() == -1 || url.getPort() == 443)
                            && url.normalize().getPath().startsWith("/wiki/");
                    default -> false;
                };
        if (!valid
                || !required(ref, "version").matches("[1-9][0-9]*")
                || !ref.path("ordinal").isIntegralNumber()
                || ref.path("ordinal").asLong() < 0) throw new IllegalArgumentException();
        LocalDate.parse(required(ref, "publishedDate"));
        OffsetDateTime.parse(required(ref, "collectedAt"));
        if (ref.hasNonNull("publishedAt")) {
            OffsetDateTime.parse(required(ref, "publishedAt"));
            output.set("publishedAt", ref.get("publishedAt"));
        }
        for (String key : Set.of("source", "documentId", "version", "url", "license", "publishedDate", "collectedAt")) {
            output.put(key, required(ref, key));
        }
        output.set("ordinal", ref.get("ordinal"));
    }

    private static String required(JsonNode object, String key) {
        var field = object.path(key);
        if (!field.isString() || field.asString().isBlank() || field.asString().length() > 2048)
            throw new IllegalArgumentException();
        return field.asString();
    }
}
