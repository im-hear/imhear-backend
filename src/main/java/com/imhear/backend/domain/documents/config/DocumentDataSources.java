package com.imhear.backend.domain.documents.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/** 읽기 전용 문서 저장소의 연결·시간 제한을 한 곳에서 구성한다. */
public final class DocumentDataSources {
    private DocumentDataSources() {}

    public static HikariDataSource open(DocumentSettings settings) {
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
