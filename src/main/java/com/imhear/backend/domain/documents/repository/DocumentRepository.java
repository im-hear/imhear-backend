package com.imhear.backend.domain.documents.repository;

import com.imhear.backend.domain.documents.domain.CompanyQuery;
import com.imhear.backend.domain.documents.domain.DocumentQuery;
import com.imhear.backend.domain.documents.dto.DocumentData;
import java.util.List;

public interface DocumentRepository {
    List<DocumentData.Company> companies(CompanyQuery query);

    List<DocumentData.News> news(DocumentQuery query);

    List<DocumentData.Disclosure> disclosures(DocumentQuery query);
}
