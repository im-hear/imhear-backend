package com.imhear.backend.domain.documents.service;

import com.imhear.backend.domain.documents.domain.CompanyQuery;
import com.imhear.backend.domain.documents.domain.DocumentCursor;
import com.imhear.backend.domain.documents.domain.DocumentQuery;
import com.imhear.backend.domain.documents.dto.DocumentData;
import com.imhear.backend.domain.documents.repository.DocumentRepository;
import java.util.List;

public class DocumentService {
    private final DocumentRepository store;

    public DocumentService(DocumentRepository store) {
        this.store = store;
    }

    public DocumentData.Companies companies(String text, int limit) {
        var query = CompanyQuery.parse(text, limit);
        var rows = store.companies(query);
        return new DocumentData.Companies(
                query.query(), rows.subList(0, Math.min(rows.size(), limit)), rows.size() > limit);
    }

    public DocumentData.Page<DocumentData.News> news(String symbol, int limit, String token) {
        var query = DocumentQuery.parse(DocumentQuery.Kind.NEWS, symbol, limit, token);
        List<DocumentData.News> rows = store.news(query);
        boolean hasNext = rows.size() > limit;
        var items = rows.subList(0, Math.min(rows.size(), limit));
        String cursor = null;
        if (hasNext) {
            var last = items.getLast();
            cursor = DocumentCursor.encode(
                    query.kind(),
                    symbol,
                    last.publishedAt().toString(),
                    last.id().substring("naver-news:".length()));
        }
        return new DocumentData.Page<>(symbol, items, cursor, hasNext);
    }

    public DocumentData.Page<DocumentData.Disclosure> disclosures(String symbol, int limit, String token) {
        var query = DocumentQuery.parse(DocumentQuery.Kind.DISCLOSURES, symbol, limit, token);
        List<DocumentData.Disclosure> rows = store.disclosures(query);
        boolean hasNext = rows.size() > limit;
        var items = rows.subList(0, Math.min(rows.size(), limit));
        String cursor = null;
        if (hasNext) {
            var last = items.getLast();
            cursor = DocumentCursor.encode(
                    query.kind(), symbol, last.publishedDate().toString(), last.receiptNo());
        }
        return new DocumentData.Page<>(symbol, items, cursor, hasNext);
    }
}
