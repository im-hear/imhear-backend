package com.imhear.backend.domain.market.stream;

import com.imhear.backend.domain.market.exception.MarketFailure;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(0)
@RestControllerAdvice(assignableTypes = QuoteStreamController.class)
class QuoteStreamErrors {
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> failure(Exception error, HttpServletRequest request, HttpServletResponse response) {
        if (request.getAttribute(QuoteStreamController.SESSION_ATTRIBUTE) instanceof QuoteStreamHub.Session session)
            session.close();
        if (response.isCommitted()) return null;
        response.resetBuffer();
        String code = error instanceof RejectedExecutionException
                ? "STREAM_CAPACITY"
                : error instanceof StreamFailure stream
                        ? stream.code()
                        : error instanceof MarketFailure market ? market.code() : "INTERNAL_ERROR";
        int status =
                switch (code) {
                    case "INVALID_MARKET_QUERY" -> 400;
                    case "QUOTE_NOT_FOUND" -> 404;
                    case "STREAM_CAPACITY" -> 429;
                    case "STREAM_SLOW_CLIENT",
                            "STREAM_RECONNECT",
                            "STREAM_DISABLED",
                            "STREAM_UNAVAILABLE",
                            "STREAM_SNAPSHOT_UNORDERED",
                            "MARKET_UNAVAILABLE",
                            "STREAM_OVERFLOW",
                            "STREAM_ORDER_CONFLICT",
                            "STREAM_CLOSED" -> 503;
                    default -> 500;
                };
        var body = ProblemDetail.forStatusAndDetail(
                HttpStatus.valueOf(status),
                switch (status) {
                    case 400 -> "6자리 종목 코드를 확인해 주세요.";
                    case 404 -> "아직 수신한 시세가 없어요.";
                    case 429 -> "연결이 많아요. 잠시 후 다시 연결해 주세요.";
                    default -> "실시간 시세에 연결할 수 없어요. 잠시 후 다시 확인해 주세요.";
                });
        body.setInstance(URI.create(request.getRequestURI()));
        body.setProperty("code", code);
        body.setProperty("traceId", UUID.randomUUID().toString());
        body.setProperty("retryable", status == 429 || status == 503);
        return ResponseEntity.status(status)
                .header("Cache-Control", "no-store")
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(body);
    }
}
