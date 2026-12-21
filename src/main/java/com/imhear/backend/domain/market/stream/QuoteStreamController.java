package com.imhear.backend.domain.market.stream;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.concurrent.Callable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.async.CallableProcessingInterceptor;
import org.springframework.web.context.request.async.WebAsyncUtils;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@Tag(name = "시장 시세")
public class QuoteStreamController {
    static final String SESSION_ATTRIBUTE = QuoteStreamController.class.getName() + ".session";
    private final ObjectProvider<QuoteStreamService> services;

    public QuoteStreamController(ObjectProvider<QuoteStreamService> services) {
        this.services = services;
    }

    @GetMapping(value = "/api/v1/quotes/{symbol}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(
            summary = "종목 현재가 SSE",
            description =
                    "snapshot 후 quote.updated, 종료 전 stream.error. id는 orderKey이며 Last-Event-ID로 과거 이벤트를 재생하지 않습니다. 재연결마다 DB snapshot으로 복구합니다.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "snapshot/quote.updated의 data는 StreamQuote. heartbeat는 comment. 오류는 stream.error 후 종료.",
                content =
                        @Content(
                                mediaType = "text/event-stream",
                                schema = @Schema(implementation = StreamQuote.class))),
        @ApiResponse(
                responseCode = "400",
                description = "잘못된 종목 코드",
                content = @Content(mediaType = "application/problem+json")),
        @ApiResponse(
                responseCode = "404",
                description = "DB 시세 없음",
                content = @Content(mediaType = "application/problem+json")),
        @ApiResponse(
                responseCode = "429",
                description = "연결 상한 초과",
                content = @Content(mediaType = "application/problem+json")),
        @ApiResponse(
                responseCode = "503",
                description = "비활성·저장소 장애·정렬 불가 스냅샷",
                content = @Content(mediaType = "application/problem+json"))
    })
    public ResponseEntity<StreamingResponseBody> stream(
            @PathVariable String symbol, HttpServletRequest request, HttpServletResponse response) {
        if (!symbol.matches("[0-9]{6}")) throw new StreamFailure("INVALID_MARKET_QUERY");
        var service = services.getIfAvailable();
        if (service == null) throw new StreamFailure("STREAM_DISABLED");
        var session = service.open(symbol);
        request.setAttribute(SESSION_ATTRIBUTE, session);
        WebAsyncUtils.getAsyncManager(request)
                .registerCallableInterceptor("quote-stream", new CallableProcessingInterceptor() {
                    @Override
                    public <T> Object handleTimeout(NativeWebRequest r, Callable<T> task) {
                        session.fail("STREAM_RECONNECT");
                        return null;
                    }

                    @Override
                    public <T> Object handleError(NativeWebRequest r, Callable<T> task, Throwable error) {
                        session.close();
                        return null;
                    }

                    @Override
                    public <T> void afterCompletion(NativeWebRequest r, Callable<T> task) {
                        session.close();
                    }
                });
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .header("Cache-Control", "no-store")
                .header("X-Accel-Buffering", "no")
                // Spring 7.0.6+ wraps the supplied body in a non-flushing stream.
                // Use the servlet stream here so each SSE frame reaches the client immediately.
                .body(output -> service.write(session, response.getOutputStream()));
    }
}
