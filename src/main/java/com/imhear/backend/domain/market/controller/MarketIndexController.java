package com.imhear.backend.domain.market.controller;

import com.imhear.backend.domain.market.dto.MarketIndices;
import com.imhear.backend.domain.market.service.MarketIndexService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MarketIndexController {
    private final MarketIndexService service;

    MarketIndexController(MarketIndexService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/market/indices")
    ResponseEntity<MarketIndices> indices() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.current());
    }
}
