package com.imhear.backend.documents.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("documents.store")
public record DocumentSettings(boolean enabled, String dbUrl, String dbUser, String dbPassword, int poolSize) {
    public DocumentSettings {
        if (poolSize < 1
                || poolSize > 8
                || (enabled
                        && (dbUrl == null
                                || !dbUrl.startsWith("jdbc:postgresql://")
                                || dbUser == null
                                || dbUser.isBlank()
                                || dbPassword == null
                                || dbPassword.isBlank()))) {
            throw new IllegalArgumentException("Invalid documents PostgreSQL configuration");
        }
    }
}
