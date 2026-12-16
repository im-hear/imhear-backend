package com.imhear.backend.domain.documents.config;

import com.imhear.backend.domain.documents.controller.DocumentErrorCode;
import com.imhear.backend.domain.documents.domain.CompanyQuery;
import com.imhear.backend.domain.documents.domain.DocumentQuery;
import com.imhear.backend.domain.documents.dto.DocumentData;
import com.imhear.backend.domain.documents.exception.DocumentFailure;
import com.imhear.backend.domain.documents.repository.DocumentRepository;
import com.imhear.backend.domain.documents.repository.PostgresDocumentRepository;
import com.imhear.backend.domain.documents.service.DocumentService;
import com.imhear.backend.global.error.ApiProblemCatalog;
import com.zaxxer.hikari.HikariDataSource;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DocumentSettings.class)
class DocumentConfiguration {
    @Bean
    ApiProblemCatalog documentProblems() {
        return ApiProblemCatalog.of(DocumentErrorCode.values());
    }

    @Bean
    DocumentService documentService(DocumentRepository store) {
        return new DocumentService(store);
    }

    @Bean
    @ConditionalOnProperty(name = "documents.store.enabled", havingValue = "false", matchIfMissing = true)
    DocumentRepository disconnectedDocuments() {
        return new DocumentRepository() {
            public List<DocumentData.Company> companies(CompanyQuery query) {
                throw DocumentFailure.unavailable(null);
            }

            public List<DocumentData.News> news(DocumentQuery query) {
                throw DocumentFailure.unavailable(null);
            }

            public List<DocumentData.Disclosure> disclosures(DocumentQuery query) {
                throw DocumentFailure.unavailable(null);
            }
        };
    }

    @Bean(name = "documentsDataSource", destroyMethod = "close")
    @ConditionalOnProperty(name = "documents.store.enabled", havingValue = "true")
    HikariDataSource documentsDataSource(DocumentSettings settings) {
        return DocumentDataSources.open(settings);
    }

    @Bean
    @ConditionalOnProperty(name = "documents.store.enabled", havingValue = "true")
    DocumentRepository postgresDocuments(@Qualifier("documentsDataSource") HikariDataSource source) {
        var jdbc = new NamedParameterJdbcTemplate(source);
        jdbc.getJdbcTemplate().setQueryTimeout(3);
        return new PostgresDocumentRepository(jdbc);
    }
}
