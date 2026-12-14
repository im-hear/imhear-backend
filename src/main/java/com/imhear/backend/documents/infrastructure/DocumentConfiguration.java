package com.imhear.backend.documents.infrastructure;

import com.imhear.backend.documents.application.*;
import com.zaxxer.hikari.HikariConfig;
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
    DocumentService documentService(DocumentStore store) {
        return new DocumentService(store);
    }

    @Bean
    @ConditionalOnProperty(name = "documents.store.enabled", havingValue = "false", matchIfMissing = true)
    DocumentStore disconnectedDocuments() {
        return new DocumentStore() {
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
        return open(settings);
    }

    @Bean
    @ConditionalOnProperty(name = "documents.store.enabled", havingValue = "true")
    DocumentStore postgresDocuments(@Qualifier("documentsDataSource") HikariDataSource source) {
        var jdbc = new NamedParameterJdbcTemplate(source);
        jdbc.getJdbcTemplate().setQueryTimeout(3);
        return new PostgresDocumentStore(jdbc);
    }

    static HikariDataSource open(DocumentSettings settings) {
        var config = new HikariConfig();
        config.setPoolName("documents-read");
        config.setJdbcUrl(settings.dbUrl());
        config.setUsername(settings.dbUser());
        config.setPassword(settings.dbPassword());
        config.setReadOnly(true);
        config.setMaximumPoolSize(settings.poolSize());
        config.setMinimumIdle(0);
        config.setConnectionTimeout(3000);
        config.setValidationTimeout(1000);
        config.setInitializationFailTimeout(-1);
        config.addDataSourceProperty("connectTimeout", "2");
        config.addDataSourceProperty("socketTimeout", "3");
        config.addDataSourceProperty("readOnlyMode", "always");
        config.addDataSourceProperty("ApplicationName", "imhear-document-reader");
        config.addDataSourceProperty("options", "-c timezone=UTC -c statement_timeout=3000 -c lock_timeout=1000");
        // The database role also has SELECT-only grants; the pool flag alone is not authorization.
        config.setConnectionInitSql("SET default_transaction_read_only=on");
        return new HikariDataSource(config);
    }
}
