package com.imhear.backend.domain.market.controller;

import com.imhear.backend.domain.market.dto.StockPage;
import com.imhear.backend.domain.market.service.StockCatalogService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "market.pipeline.enabled", havingValue = "true")
class StockCatalogController {
    private final StockCatalogService service;

    StockCatalogController(StockCatalogService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/market/stocks")
    ResponseEntity<StockPage> search(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 50 || query.length() > 80 || (long) page * size > 100_000) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.search(query, page, size));
    }
}
