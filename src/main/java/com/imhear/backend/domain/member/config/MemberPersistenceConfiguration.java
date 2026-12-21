package com.imhear.backend.domain.member.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
@EnableConfigurationProperties(MemberSettings.class)
@EnableTransactionManagement
@EnableJpaRepositories(
        basePackages = {"com.imhear.backend.domain.member.repository", "com.imhear.backend.domain.order.repository"},
        entityManagerFactoryRef = "memberEntityManagerFactory",
        transactionManagerRef = "memberTransactionManager")
public class MemberPersistenceConfiguration {
    @Bean(destroyMethod = "close")
    HikariDataSource memberDataSource(MemberSettings settings) {
        var config = new HikariConfig();
        config.setJdbcUrl(settings.dbUrl());
        config.setUsername(settings.dbUser());
        config.setPassword(settings.dbPassword());
        config.setMaximumPoolSize(5);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(3000);
        config.setValidationTimeout(2000);
        config.setPoolName("member");
        config.addDataSourceProperty("connectionTimeZone", "UTC");
        config.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        config.addDataSourceProperty("socketTimeout", "5000");
        return new HikariDataSource(config);
    }

    @Bean(initMethod = "migrate")
    Flyway memberFlyway(@Qualifier("memberDataSource") HikariDataSource source) {
        return Flyway.configure()
                .dataSource(source)
                .locations("classpath:db/member")
                .table("member_schema_history")
                .cleanDisabled(true)
                .load();
    }

    @Bean
    @DependsOn("memberFlyway")
    LocalContainerEntityManagerFactoryBean memberEntityManagerFactory(
            @Qualifier("memberDataSource") HikariDataSource source) {
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(source);
        factory.setPackagesToScan("com.imhear.backend.domain.member.domain", "com.imhear.backend.domain.order.domain");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setPersistenceUnitName("member");
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto",
                "validate",
                "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy",
                "hibernate.jdbc.time_zone",
                "UTC",
                "hibernate.query.timeout",
                3000));
        return factory;
    }

    @Bean
    JpaTransactionManager memberTransactionManager(
            @Qualifier("memberEntityManagerFactory") EntityManagerFactory factory) {
        var manager = new JpaTransactionManager(factory);
        manager.setDefaultTimeout(5);
        return manager;
    }
}
