package com.imhear.backend.domain.market.controller;

import com.imhear.backend.domain.market.repository.RedisMysqlPipelineStore;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "market.pipeline.enabled", havingValue = "true")
class StockCatalogController {
    private final JdbcTemplate jdbc;

    StockCatalogController(RedisMysqlPipelineStore store) {
        jdbc = store.readOnlyJdbc();
    }

    record StockRow(String symbol, String name, String market) {}

    record StockPage(List<StockRow> items, long total, int page, int size) {}

    @GetMapping("/api/v1/market/stocks")
    ResponseEntity<StockPage> search(
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 50 || query.length() > 80 || (long) page * size > 100_000) {
            return ResponseEntity.badRequest().build();
        }
        String term =
                "%" + query.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        String where = " WHERE name LIKE ? OR symbol LIKE ?";
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM market_stock_catalog" + where, Long.class, term, term);
        List<StockRow> items = jdbc.query(
                "SELECT symbol,name,market FROM market_stock_catalog" + where + " ORDER BY symbol LIMIT ? OFFSET ?",
                (rs, row) -> new StockRow(rs.getString(1), rs.getString(2), rs.getString(3)),
                term,
                term,
                size,
                page * size);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new StockPage(items, total, page, size));
    }
}
