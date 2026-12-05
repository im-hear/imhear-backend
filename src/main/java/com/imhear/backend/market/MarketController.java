package com.imhear.backend.market;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/api/v1")
class MarketController {
    private final MarketService service;

    MarketController(MarketService service) {
        this.service = service;
    }

    @GetMapping("/quotes/{symbol}")
    MarketData.Quote quote(@PathVariable String symbol) {
        return service.quote(symbol);
    }

    @GetMapping("/bars/{symbol}")
    MarketData.Bars bars(
            @PathVariable String symbol,
            @RequestParam Instant start,
            @RequestParam Instant end,
            @RequestParam(defaultValue = "1") int intervalMinutes) {
        return service.bars(symbol, start, end, intervalMinutes);
    }
}

@RestControllerAdvice(assignableTypes = MarketController.class)
class MarketErrors {
    @ExceptionHandler(MarketFailure.class)
    ResponseEntity<Map<String, String>> failure(MarketFailure error) {
        return ResponseEntity.status(error.status)
                .header("Cache-Control", "no-store")
                .body(Map.of("code", error.code, "message", error.getMessage()));
    }

    @ExceptionHandler({
        MethodArgumentTypeMismatchException.class,
        org.springframework.web.bind.MissingServletRequestParameterException.class
    })
    ResponseEntity<Map<String, String>> badQuery(Exception error) {
        return failure(MarketFailure.invalid());
    }
}
