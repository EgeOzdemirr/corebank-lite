package io.github.egeozdemirr.corebank.security;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * The security library is technical code shared by the services (ADR-0001): it knows neither a service, nor a
 * domain, nor the event contracts; a service keeps its own endpoint rules and token converter.
 */
@AnalyzeClasses(packages = "io.github.egeozdemirr.corebank.security",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule NO_SERVICE_DOMAIN_OR_CONTRACT_CODE = noClasses()
            .should().dependOnClassesThat(resideInAPackage("io.github.egeozdemirr.corebank..")
                    .and(resideOutsideOfPackage("io.github.egeozdemirr.corebank.security..")))
            .because("the library is shared by every service and must not know any of them (ADR-0001)");
}
