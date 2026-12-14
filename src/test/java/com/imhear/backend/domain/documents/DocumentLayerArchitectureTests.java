package com.imhear.backend.domain.documents;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;

import com.tngtech.archunit.core.importer.*;
import org.junit.jupiter.api.Test;

class DocumentLayerArchitectureTests {
    @Test
    void domainFilesLiveInTheirOwnLayerAndFollowTheRequestDirection() {
        var code = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.imhear.backend.domain.documents", "com.imhear.backend.global.config");
        classes()
                .that()
                .haveSimpleName("OpenApiConfiguration")
                .should()
                .resideInAPackage("com.imhear.backend.global.config")
                .check(code);
        classes()
                .that()
                .haveSimpleName("DocumentController")
                .should()
                .resideInAPackage("..domain.documents.controller")
                .check(code);
        classes()
                .that()
                .haveSimpleName("DocumentService")
                .should()
                .resideInAPackage("..domain.documents.service")
                .check(code);
        classes()
                .that()
                .haveSimpleName("DocumentData")
                .should()
                .resideInAPackage("..domain.documents.dto")
                .check(code);
        classes()
                .that()
                .haveSimpleName("DocumentFailure")
                .should()
                .resideInAPackage("..domain.documents.exception")
                .check(code);
        noClasses()
                .that()
                .resideInAPackage("..domain.documents.controller..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("org.springframework.jdbc..", "..domain.documents.config..")
                .check(code);
        noClasses()
                .that()
                .resideInAPackage("..domain.documents.service..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "..domain.documents.controller..",
                        "..domain.documents.config..",
                        "org.springframework.http..",
                        "org.springframework.web..",
                        "org.springframework.jdbc..")
                .check(code);
        noClasses()
                .that()
                .resideInAPackage("..domain.documents.repository..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "..domain.documents.controller..",
                        "..domain.documents.service..",
                        "org.springframework.http..",
                        "org.springframework.web..")
                .check(code);
        noClasses()
                .that()
                .resideInAnyPackage(
                        "..domain.documents.domain..", "..domain.documents.dto..", "..domain.documents.exception..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "..domain.documents.controller..",
                        "..domain.documents.service..",
                        "..domain.documents.repository..",
                        "org.springframework.http..",
                        "org.springframework.web..")
                .check(code);
    }
}
