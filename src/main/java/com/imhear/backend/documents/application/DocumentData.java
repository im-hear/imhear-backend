package com.imhear.backend.documents.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class DocumentData {
    private DocumentData() {}

    public record Company(String symbol, String companyName) {}

    public record Companies(String query, List<Company> items, boolean hasMore) {
        public Companies {
            items = List.copyOf(items);
        }
    }

    public record Page<T>(String symbol, List<T> items, String nextCursor, boolean hasNext) {
        public Page {
            items = List.copyOf(items);
        }
    }

    public record News(
            String id,
            String symbol,
            String companyName,
            String title,
            Instant publishedAt,
            Instant collectedAt,
            String source,
            String originalUrl,
            String providerUrl,
            int revision,
            String contentHash,
            String summary,
            String summaryType,
            String searchQuery,
            Instant summaryObservedAt,
            String summaryContentHash) {}

    public record Disclosure(
            String id,
            String receiptNo,
            String symbol,
            String corpCode,
            String companyName,
            String title,
            LocalDate publishedDate,
            Instant collectedAt,
            String source,
            String originalUrl,
            int revision) {}
}
