package com.imhear.backend.domain.market.repository;

import com.imhear.backend.domain.market.dto.StockPage;
import org.springframework.jdbc.core.JdbcTemplate;

public class StockCatalogRepository {
    private final JdbcTemplate jdbc;

    public StockCatalogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public StockPage search(String query, int page, int size) {
        String term =
                "%" + query.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        String where = " WHERE name LIKE ? OR symbol LIKE ?";
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM market_stock_catalog" + where, Long.class, term, term);
        var items = jdbc.query(
                "SELECT symbol,name,market FROM market_stock_catalog" + where + " ORDER BY symbol LIMIT ? OFFSET ?",
                (rs, row) -> new StockPage.StockRow(rs.getString(1), rs.getString(2), rs.getString(3)),
                term,
                term,
                size,
                page * size);
        return new StockPage(items, total, page, size);
    }
}
