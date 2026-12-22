package com.imhear.backend.domain.market.controller;

import com.imhear.backend.domain.market.dto.MarketData;
import com.imhear.backend.domain.market.exception.MarketFailure;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Order(0)
@RestControllerAdvice(
        assignableTypes = {MarketController.class, MarketIndexController.class, MarketRankingController.class})
class MarketErrors {
    @ExceptionHandler(MarketFailure.class)
    ResponseEntity<MarketData.ApiError> failure(MarketFailure error) {
        int status =
                switch (error.reason()) {
                    case INVALID_MARKET_QUERY -> 400;
                    case QUOTE_NOT_FOUND -> 404;
                    case MARKET_UNAVAILABLE -> 503;
                };
        return ResponseEntity.status(status)
                .header("Cache-Control", "no-store")
                .body(new MarketData.ApiError(error.code(), error.getMessage()));
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    ResponseEntity<MarketData.ApiError> badQuery(Exception error) {
        return failure(MarketFailure.invalid());
    }
}
