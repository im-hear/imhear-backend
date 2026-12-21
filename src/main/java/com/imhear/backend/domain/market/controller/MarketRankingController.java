package com.imhear.backend.domain.market.controller;

import com.imhear.backend.domain.market.dto.MarketRanking;
import com.imhear.backend.domain.market.service.MarketRankingService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MarketRankingController {
    private final MarketRankingService service;

    MarketRankingController(MarketRankingService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/market/ranking")
    ResponseEntity<MarketRanking> ranking() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.current());
    }
}
