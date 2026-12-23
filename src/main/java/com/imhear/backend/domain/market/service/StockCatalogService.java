package com.imhear.backend.domain.market.service;

import com.imhear.backend.domain.market.dto.StockPage;
import com.imhear.backend.domain.market.repository.StockCatalogRepository;

public class StockCatalogService {
    private final StockCatalogRepository repository;

    public StockCatalogService(StockCatalogRepository repository) {
        this.repository = repository;
    }

    public StockPage search(String query, int page, int size) {
        return repository.search(query, page, size);
    }
}
