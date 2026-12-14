package com.imhear.backend.documents.repository;

import com.imhear.backend.documents.dto.DocumentData;
import com.imhear.backend.documents.query.CompanyQuery;
import com.imhear.backend.documents.query.DocumentQuery;
import java.util.List;

public interface DocumentRepository {
    List<DocumentData.Company> companies(CompanyQuery query);

    List<DocumentData.News> news(DocumentQuery query);

    List<DocumentData.Disclosure> disclosures(DocumentQuery query);
}
