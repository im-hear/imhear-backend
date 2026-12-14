package com.imhear.backend.documents.application;

import java.util.List;

public interface DocumentStore {
    List<DocumentData.News> news(DocumentQuery query);

    List<DocumentData.Disclosure> disclosures(DocumentQuery query);
}
