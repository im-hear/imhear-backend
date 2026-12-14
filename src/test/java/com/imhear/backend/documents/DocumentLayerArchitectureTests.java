package com.imhear.backend.documents;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;

import com.tngtech.archunit.core.importer.*;
import org.junit.jupiter.api.Test;

class DocumentLayerArchitectureTests {
    @Test
    void domainFilesLiveInTheirOwnLayerAndFollowTheRequestDirection() {
        var code = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.imhear.backend.documents");
        classes()
                .that()
                .haveSimpleName("DocumentController")
                .should()
                .resideInAPackage("..documents.controller")
                .check(code);
        classes()
                .that()
                .haveSimpleName("DocumentService")
                .should()
                .resideInAPackage("..documents.service")
                .check(code);
        classes()
                .that()
                .haveSimpleName("DocumentData")
                .should()
                .resideInAPackage("..documents.dto")
                .check(code);
        classes()
                .that()
                .haveSimpleName("DocumentFailure")
                .should()
                .resideInAPackage("..documents.exception")
                .check(code);
        noClasses()
                .that()
                .resideInAPackage("..documents.controller..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("org.springframework.jdbc..", "..documents.config..")
                .check(code);
        noClasses()
                .that()
                .resideInAPackage("..documents.service..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "..documents.controller..",
                        "..documents.config..",
                        "org.springframework.http..",
                        "org.springframework.web..",
                        "org.springframework.jdbc..")
                .check(code);
        noClasses()
                .that()
                .resideInAPackage("..documents.repository..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "..documents.controller..",
                        "..documents.service..",
                        "org.springframework.http..",
                        "org.springframework.web..")
                .check(code);
        noClasses()
                .that()
                .resideInAnyPackage("..documents.query..", "..documents.dto..", "..documents.exception..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "..documents.controller..",
                        "..documents.service..",
                        "..documents.repository..",
                        "org.springframework.http..",
                        "org.springframework.web..")
                .check(code);
    }
}
