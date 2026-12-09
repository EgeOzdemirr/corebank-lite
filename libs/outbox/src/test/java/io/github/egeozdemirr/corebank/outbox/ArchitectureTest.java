package io.github.egeozdemirr.corebank.outbox;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * The outbox library is technical code shared by the services (ADR-0001): it knows neither a service, nor a domain,
 * nor the event contracts; the service hands it finished messages. It writes and reads its table with JDBC, so a
 * service's JPA mapping never meets it.
 */
@AnalyzeClasses(packages = "io.github.egeozdemirr.corebank.outbox",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule NO_SERVICE_DOMAIN_OR_CONTRACT_CODE = noClasses()
            .should().dependOnClassesThat(resideInAPackage("io.github.egeozdemirr.corebank..")
                    .and(resideOutsideOfPackage("io.github.egeozdemirr.corebank.outbox..")))
            .because("the library is shared by every service and must not know any of them (ADR-0001)");

    @ArchTest
    static final ArchRule NO_JPA = noClasses()
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.hibernate..")
            .because("the outbox table is written and read with JDBC only");
}
