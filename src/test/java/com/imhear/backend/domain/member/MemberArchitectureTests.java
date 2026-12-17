package com.imhear.backend.domain.member;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;

import com.tngtech.archunit.core.importer.*;
import org.junit.jupiter.api.Test;

class MemberArchitectureTests {
    @Test
    void memberLayersDoNotBypassTheServiceOrReferenceControllersBackwards() {
        var classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.imhear.backend.domain.member");
        noClasses()
                .that()
                .resideInAPackage("..member.controller..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("jakarta.persistence..", "org.springframework.jdbc..", "..member.repository..")
                .check(classes);
        noClasses()
                .that()
                .resideInAPackage("..member.repository..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("..member.controller..", "..member.service..")
                .check(classes);
        noClasses()
                .that()
                .resideInAPackage("..member.domain..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("..member.controller..", "..member.service..", "..member.repository..")
                .check(classes);
    }
}
