package io.github.egeozdemirr.corebank.aml;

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
 * transaction annotations. Kafka and the event contracts are known by the detection topology only (ADR-0028). The
 * skeleton has no api or application classes yet; their rules hold as soon as the first one arrives.
 */
@AnalyzeClasses(packages = "io.github.egeozdemirr.corebank.aml", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String DOMAIN = "..aml.domain..";
    private static final String APPLICATION = "..aml.application..";
    private static final String API = "..aml.api..";
    private static final String INFRASTRUCTURE = "..aml.infrastructure..";
    private static final String DETECTION = "..aml.infrastructure.detection..";
    private static final String ALERT_STORE = "..aml.infrastructure.alertstore..";
    private static final String PARTY_HOLD = "..aml.infrastructure.party..";
    private static final String MESSAGING = "..aml.infrastructure.messaging..";
    private static final String ACCOUNT_CUSTOMERS = "..aml.infrastructure.risk..";
    private static final String OUTBOX = "..aml.infrastructure.outbox..";

    @ArchTest
    static final ArchRule LAYERS_RESPECT_DEPENDENCY_DIRECTION = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .withOptionalLayers(true)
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
                    "org.springframework.stereotype..", "org.springframework.transaction.annotation..")
            .allowEmptyShould(true);

    /**
     * The topology, the alert store and the parties' hold translate published events into the service's own model, and
     * the outbox adapter translates the whitelist's changes into published events (ADR-0001). The adapter does not know
     * Kafka: libs/outbox sends what it writes (ADR-0007).
     */
    @ArchTest
    static final ArchRule ONLY_THE_CONSUMERS_AND_THE_OUTBOX_KNOW_THE_EVENT_CONTRACTS = noClasses()
            .that().resideOutsideOfPackages(DETECTION, ALERT_STORE, PARTY_HOLD, ACCOUNT_CUSTOMERS, MESSAGING, OUTBOX)
            .should().dependOnClassesThat().resideInAnyPackage(
                    "io.github.egeozdemirr.corebank.contracts", "io.github.egeozdemirr.corebank.contracts.events..");

    @ArchTest
    static final ArchRule ONLY_THE_CONSUMERS_KNOW_KAFKA = noClasses()
            .that().resideOutsideOfPackages(DETECTION, ALERT_STORE, PARTY_HOLD, ACCOUNT_CUSTOMERS, MESSAGING)
            .should().dependOnClassesThat().resideInAnyPackage("org.apache.kafka..", "org.springframework.kafka..");

    /** Rows will be written with SQL only; an ORM would hide when and how rows are touched. */
    @ArchTest
    static final ArchRule NO_ORM = noClasses().should().dependOnClassesThat()
            .resideInAnyPackage("jakarta.persistence..", "org.hibernate..");

    /** Nothing is put in the logging context, so no JSON line can carry a user id (ADR-0019). */
    @ArchTest
    static final ArchRule NOTHING_USES_THE_LOGGING_CONTEXT = noClasses()
            .should().dependOnClassesThat().haveFullyQualifiedName("org.slf4j.MDC");

    @ArchTest
    static final ArchRule DEPENDENCIES_ARE_CONSTRUCTOR_INJECTED = NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

    /** Detection runs in event time; the system time would make it depend on when events happen to be read. */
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
