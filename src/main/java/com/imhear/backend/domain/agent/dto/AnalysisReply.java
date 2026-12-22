package com.imhear.backend.domain.agent.dto;

import java.time.Instant;
import java.util.Map;

public record AnalysisReply(
        String symbol, String status, String answer, String horizon, String sourceRef, Instant asOf) {
    private static final Map<String, String> INTERVALS = Map.of("recent", "DAY", "quarter", "WEEK", "year", "MONTH");

    public boolean matches(String expected) {
        if (!expected.equals(symbol) || answer == null || answer.isBlank() || answer.length() > 2000 || status == null)
            return false;
        if (status.equals("CLARIFY")) return horizon == null && sourceRef == null && asOf == null;
        if (horizon == null || !INTERVALS.containsKey(horizon)) return false;
        if (status.equals("INSUFFICIENT_EVIDENCE")) return sourceRef == null && asOf == null;
        return (status.equals("SUCCESS") || status.equals("PARTIAL"))
                && asOf != null
                && !asOf.isAfter(Instant.now())
                && sourceRef != null
                && sourceRef.matches("[a-zA-Z0-9._-]{1,100}:" + symbol + ":" + INTERVALS.get(horizon)
                        + ":[0-9]{4}-[0-9]{2}-[0-9]{2}:[0-9]{4}-[0-9]{2}-[0-9]{2}");
    }
}
