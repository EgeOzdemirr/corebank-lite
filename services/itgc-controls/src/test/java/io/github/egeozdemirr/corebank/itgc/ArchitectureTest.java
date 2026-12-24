package io.github.egeozdemirr.corebank.itgc;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Set;

/**
 * Guards the layer rules in CLAUDE.md: api -> application -> domain, infrastructure implements application ports, the
 * domain depends on nothing but the JDK, the application layer knows Spring only through its stereotype and
 * transaction annotations; and that the service writes nowhere but to its own database ({@link IndependenceRules}).
 */
@AnalyzeClasses(packages = "io.github.egeozdemirr.corebank.itgc", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String DOMAIN = "..itgc.domain..";
    private static final String APPLICATION = "..itgc.application..";
    private static final String API = "..itgc.api..";
    private static final String INFRASTRUCTURE = "..itgc.infrastructure..";

    @ArchTest
    static final ArchRule LAYERS_RESPECT_DEPENDENCY_DIRECTION = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Api").definedBy(API)
            .layer("Application").definedBy(APPLICATION)
            .layer("Domain").definedBy(DOMAIN)
            .layer("Infrastructure").definedBy(INFRASTRUCTURE)
            .whereLayer("Api").mayNotBeAccessedByAnyLayer()
            .whereLayer("Infrastructure").mayNotBeAccessedByAnyLayer()
            .whereLayer("Application").mayOnlyBeAccessedByLayers("Api", "Infrastructure")
            .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "Api", "Infrastructure");

    @ArchTest
    static final ArchRule DOMAIN_IS_FRAMEWORK_FREE = classes().that().resideInAPackage(DOMAIN)
            .should().onlyDependOnClassesThat().resideInAnyPackage("java..", DOMAIN);

    @ArchTest
    static final ArchRule APPLICATION_USES_ONLY_STEREOTYPE_AND_TRANSACTION_ANNOTATIONS = classes()
            .that().resideInAPackage(APPLICATION)
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                    "java..", "org.slf4j..", DOMAIN, APPLICATION,
                    "org.springframework.stereotype..", "org.springframework.transaction.annotation..");

    @ArchTest
    static final ArchRule ONLY_PERSISTENCE_KNOWS_THE_DATABASE = IndependenceRules.ONLY_PERSISTENCE_KNOWS_THE_DATABASE;

    @ArchTest
    static final ArchRule HTTP_CALLS_ONLY_READ = IndependenceRules.HTTP_CALLS_ONLY_READ;

    @ArchTest
    static final ArchRule NO_OTHER_HTTP_CLIENT = IndependenceRules.NO_OTHER_HTTP_CLIENT;

    @ArchTest
    static final ArchRule NOTHING_PUBLISHES_TO_OR_ADMINISTERS_KAFKA =
            IndependenceRules.NOTHING_PUBLISHES_TO_OR_ADMINISTERS_KAFKA;

    @ArchTest
    static final ArchRule NO_ADMINISTRATION_CLIENT_AND_NO_INTERNAL_API =
            IndependenceRules.NO_ADMINISTRATION_CLIENT_AND_NO_INTERNAL_API;

    /** Rows are written with SQL only; an ORM would hide when and how rows are touched. */
    @ArchTest
    static final ArchRule NO_ORM = noClasses().should().dependOnClassesThat()
            .resideInAnyPackage("jakarta.persistence..", "org.hibernate..");

    /** Nothing is put in the logging context, so no JSON line can carry a user id (ADR-0019). */
    @ArchTest
    static final ArchRule NOTHING_USES_THE_LOGGING_CONTEXT = noClasses()
            .should().dependOnClassesThat().haveFullyQualifiedName("org.slf4j.MDC");

    @ArchTest
    static final ArchRule DEPENDENCIES_ARE_CONSTRUCTOR_INJECTED = NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

    /** A control's result names its period, so the time always comes from the injected clock. */
    @ArchTest
    static final ArchRule NOTHING_READS_THE_SYSTEM_TIME = noClasses()
            .should().callMethodWhere(DescribedPredicate.describe("reads the system time",
                    ArchitectureTest::readsSystemTime));

    private static final Set<Class<?>> DATE_TIME_TYPES = Set.of(Instant.class, OffsetDateTime.class,
            ZonedDateTime.class, LocalDateTime.class, LocalDate.class, LocalTime.class);

    private static boolean readsSystemTime(JavaCall<?> call) {
        boolean noArgumentNow = "now".equals(call.getName()) && call.getTarget().getRawParameterTypes().isEmpty()
                && DATE_TIME_TYPES.stream().anyMatch(type -> call.getTargetOwner().isEquivalentTo(type));
        boolean currentTimeMillis = call.getTargetOwner().isEquivalentTo(System.class)
                && "currentTimeMillis".equals(call.getName());
        return noArgumentNow || currentTimeMillis;
    }
}
