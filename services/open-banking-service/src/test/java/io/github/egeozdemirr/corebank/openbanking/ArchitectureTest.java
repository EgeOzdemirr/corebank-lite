package io.github.egeozdemirr.corebank.openbanking;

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
import java.time.Clock;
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
 * transaction annotations, the event contracts are known by the outbox adapter only, the gRPC contracts by the gRPC
 * adapter only, Kafka by the outbox library only, and time comes only from the Clock.
 */
@AnalyzeClasses(packages = "io.github.egeozdemirr.corebank.openbanking",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String API = "..openbanking.api..";
    private static final String DOMAIN = "..openbanking.domain..";
    private static final String APPLICATION = "..openbanking.application..";
    private static final String INFRASTRUCTURE = "..openbanking.infrastructure..";
    private static final String INFRASTRUCTURE_OUTBOX = "..openbanking.infrastructure.outbox..";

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
            .whereLayer("Domain").mayOnlyBeAccessedByLayers("Api", "Application", "Infrastructure");

    @ArchTest
    static final ArchRule DOMAIN_IS_FRAMEWORK_FREE = classes().that().resideInAPackage(DOMAIN)
            .should().onlyDependOnClassesThat().resideInAnyPackage("java..", DOMAIN);

    @ArchTest
    static final ArchRule APPLICATION_USES_ONLY_STEREOTYPE_AND_TRANSACTION_ANNOTATIONS = classes()
            .that().resideInAPackage(APPLICATION)
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                    "java..", "org.slf4j..", DOMAIN, APPLICATION,
                    "org.springframework.stereotype..", "org.springframework.transaction.annotation..");

    /** HTTP stays in the api layer, plus the request filter and the security rules of infrastructure. */
    @ArchTest
    static final ArchRule WEB_ONLY_AT_THE_EDGE = noClasses()
            .that().resideInAnyPackage(DOMAIN, APPLICATION)
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web..", "jakarta.servlet..",
                    "org.springframework.http..", "org.springframework.security..");

    /** Only the gRPC adapter knows account-service's contract (ADR-0004); the IBAN in its answers goes no further. */
    @ArchTest
    static final ArchRule ONLY_THE_GRPC_ADAPTER_KNOWS_THE_GRPC_CONTRACTS = noClasses()
            .that().resideOutsideOfPackage("..openbanking.infrastructure.grpc..")
            .should().dependOnClassesThat().resideInAnyPackage("io.github.egeozdemirr.corebank.contracts.grpc..",
                    "io.grpc..");

    /** Only the outbox adapter translates the domain's events into the published contracts (ADR-0007). */
    @ArchTest
    static final ArchRule ONLY_THE_OUTBOX_ADAPTER_KNOWS_THE_EVENT_CONTRACTS = noClasses()
            .that().resideOutsideOfPackage(INFRASTRUCTURE_OUTBOX)
            .should().dependOnClassesThat().resideInAnyPackage(
                    "io.github.egeozdemirr.corebank.contracts", "io.github.egeozdemirr.corebank.contracts.events..");

    /** The outbox library is the only code that talks to Kafka (ADR-0007). */
    @ArchTest
    static final ArchRule ONLY_THE_OUTBOX_LIBRARY_KNOWS_KAFKA = noClasses().should().dependOnClassesThat()
            .resideInAnyPackage("org.apache.kafka..", "org.springframework.kafka..");

    /** Rows are written with SQL only; an ORM would hide when and how rows are touched. */
    @ArchTest
    static final ArchRule NO_ORM = noClasses().should().dependOnClassesThat()
            .resideInAnyPackage("jakarta.persistence..", "org.hibernate..");

    /** The logging context carries only the request's correlation id, written and read by the request context. */
    @ArchTest
    static final ArchRule ONLY_THE_REQUEST_CONTEXT_READS_THE_LOGGING_CONTEXT = noClasses()
            .that().resideOutsideOfPackage("..openbanking.infrastructure.context..")
            .should().dependOnClassesThat().haveFullyQualifiedName("org.slf4j.MDC");

    @ArchTest
    static final ArchRule DEPENDENCIES_ARE_CONSTRUCTOR_INJECTED = NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

    /**
     * Time comes only from the injected {@link Clock}: it is UTC, ticks in microseconds like PostgreSQL and can be
     * fixed in tests. Reading the system time directly bypasses all three.
     */
    @ArchTest
    static final ArchRule TIME_COMES_ONLY_FROM_THE_CLOCK = noClasses()
            .should().callMethodWhere(DescribedPredicate.describe(
                    "reads the system time instead of the injected Clock",
                    ArchitectureTest::readsSystemTime));

    @ArchTest
    static final ArchRule ONLY_CONFIGURATION_CREATES_THE_SYSTEM_CLOCK = noClasses()
            .that().resideOutsideOfPackage("..openbanking.infrastructure.config..")
            .should().callMethodWhere(DescribedPredicate.describe(
                    "creates a system clock",
                    call -> call.getTargetOwner().isEquivalentTo(Clock.class)
                            && call.getName().startsWith("system")));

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
