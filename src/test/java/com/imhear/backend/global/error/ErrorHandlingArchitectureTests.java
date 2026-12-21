package com.imhear.backend.global.error;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.*;
import com.tngtech.archunit.core.importer.*;
import com.tngtech.archunit.lang.*;
import fixtures.errors.ErrorFixtures.*;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.*;

class ErrorHandlingArchitectureTests {
    private static final Set<String> LEGACY = Set.of(
            "com.imhear.backend.domain.market.controller.MarketErrors",
            "com.imhear.backend.domain.market.stream.QuoteStreamErrors");

    private static final ArchRule ADVICE_REUSE = classes()
            .that()
            .areAnnotatedWith(ControllerAdvice.class)
            .or()
            .areMetaAnnotatedWith(ControllerAdvice.class)
            .and()
            .doNotHaveFullyQualifiedName("com.imhear.backend.domain.market.controller.MarketErrors")
            .and()
            .doNotHaveFullyQualifiedName("com.imhear.backend.domain.market.stream.QuoteStreamErrors")
            .should()
            .beAssignableTo(GlobalExceptionHandler.class)
            .because("신규 Advice는 중앙 MVC 4xx/5xx 분류와 안전한 응답 정책을 재사용한다");

    private static final ArchRule HANDLER_PLACEMENT = methods()
            .that()
            .areAnnotatedWith(ExceptionHandler.class)
            .should(new ArchCondition<JavaMethod>("use the central handler hierarchy or the legacy boundary") {
                @Override
                public void check(JavaMethod method, ConditionEvents events) {
                    JavaClass owner = method.getOwner();
                    boolean valid =
                            LEGACY.contains(owner.getName()) || owner.isAssignableTo(GlobalExceptionHandler.class);
                    events.add(new SimpleConditionEvent(method, valid, method.getFullName()));
                }
            });

    private static final ArchRule DOMAIN_BOUNDARY = noClasses()
            .that()
            .resideInAnyPackage(
                    "..application..", "..domain.*.domain..", "..domain.*.service..", "..domain.*.exception..")
            .or()
            .areAssignableTo(BusinessErrorCode.class)
            .or()
            .areAssignableTo(BusinessException.class)
            .should()
            .dependOnClassesThat()
            .resideInAnyPackage("org.springframework.http..", "org.springframework.web..")
            .allowEmptyShould(true);

    @Test
    void productionUsesCentralFailureBoundaries() {
        JavaClasses production = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.imhear.backend");
        classes()
                .that()
                .haveSimpleName("GlobalExceptionHandler")
                .should()
                .resideInAPackage("com.imhear.backend.global.error")
                .check(production);
        ADVICE_REUSE.check(production);
        HANDLER_PLACEMENT.check(production);
        DOMAIN_BOUNDARY.check(production);
    }

    @Test
    void rulesDetectAnIndependentAdviceAndALocalCatchAll() {
        JavaClasses invalid = new ClassFileImporter().importClasses(IndependentAdvice.class, LocalCatchAll.class);
        assertThat(ADVICE_REUSE.evaluate(invalid).hasViolation()).isTrue();
        assertThat(HANDLER_PLACEMENT.evaluate(invalid).hasViolation()).isTrue();
        JavaClasses valid = new ClassFileImporter().importClasses(SharedAdvice.class, GlobalExceptionHandler.class);
        ADVICE_REUSE.check(valid);
        HANDLER_PLACEMENT.check(valid);
    }
}
