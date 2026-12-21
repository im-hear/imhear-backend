package com.imhear.backend.domain.market;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import fixtures.market.controller.InvalidController;
import fixtures.market.domain.InvalidDomain;
import fixtures.market.repository.InvalidRepository;
import fixtures.market.service.InvalidService;
import org.junit.jupiter.api.Test;

class MarketLayerArchitectureTests {
    private static final ArchRule CONTROLLER = noClasses()
            .that()
            .resideInAPackage("..market.controller..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "..market.repository..",
                    "java.sql..",
                    "javax.sql..",
                    "org.springframework.jdbc..",
                    "io.lettuce..",
                    "org.springframework.data.redis..");

    private static final ArchRule SERVICE = noClasses()
            .that()
            .resideInAPackage("..market.service..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "..market.controller..",
                    "org.springframework.http..",
                    "org.springframework.web..",
                    "jakarta.servlet..",
                    "java.sql..",
                    "javax.sql..",
                    "org.springframework.jdbc..",
                    "io.lettuce..",
                    "org.springframework.data.redis..");

    private static final ArchRule REPOSITORY = noClasses()
            .that()
            .resideInAPackage("..market.repository..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "..market.controller..",
                    "..market.service..",
                    "org.springframework.http..",
                    "org.springframework.web..",
                    "jakarta.servlet..");

    private static final ArchRule MODEL = noClasses()
            .that()
            .resideInAnyPackage("..market.domain..", "..market.dto..", "..market.exception..")
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage(
                    "..market.controller..",
                    "..market.service..",
                    "..market.repository..",
                    "org.springframework.http..",
                    "org.springframework.web..",
                    "jakarta.servlet..");

    @Test
    void marketReadsFollowLayerBoundaries() {
        var code = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.imhear.backend");
        noClasses().should().resideInAPackage("com.imhear.backend.market..").check(code);
        CONTROLLER.check(code);
        SERVICE.check(code);
        REPOSITORY.check(code);
        MODEL.check(code);
    }

    @Test
    void rulesRejectDirectDatabaseAccessHttpCouplingAndReverseDependencies() {
        var invalid = new ClassFileImporter()
                .importClasses(
                        InvalidController.class, InvalidService.class, InvalidRepository.class, InvalidDomain.class);
        for (var rule : java.util.List.of(CONTROLLER, SERVICE, REPOSITORY, MODEL)) {
            assertThat(rule.evaluate(invalid).hasViolation())
                    .as(rule.getDescription())
                    .isTrue();
        }
    }
}
