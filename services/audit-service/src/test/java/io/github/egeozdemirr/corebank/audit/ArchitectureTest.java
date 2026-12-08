package io.github.egeozdemirr.corebank.audit;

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
import org.springframework.web.bind.annotation.RestController;

/**
 * Guards the layer rules in CLAUDE.md: api -> application -> domain, infrastructure implements application ports,
 * the domain depends on nothing but the JDK, the application layer knows Spring only through its stereotype and
 * transaction annotations, the event contracts are known by the message reader only, Kafka by the messaging adapters
 * only, Tink by the crypto adapter only, verification needs no key, and time comes only from the Clock.
 */
@AnalyzeClasses(packages = "io.github.egeozdemirr.corebank.audit", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String DOMAIN = "..audit.domain..";
    private static final String APPLICATION = "..audit.application..";
    private static final String API = "..audit.api..";
    private static final String INFRASTRUCTURE = "..audit.infrastructure..";
    private static final String API_MESSAGING = "..audit.api.messaging..";
    private static final String INFRASTRUCTURE_MESSAGING = "..audit.infrastructure.messaging..";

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
    static final ArchRule CONTROLLERS_LIVE_IN_API = classes().that().areAnnotatedWith(RestController.class)
            .should().resideInAPackage(API);

    @ArchTest
    static final ArchRule API_DOES_NOT_REACH_PORTS = noClasses().that().resideInAPackage(API)
            .should().dependOnClassesThat().resideInAPackage("..audit.application.port..");

    /** The message reader translates published events into the audit trail's own model (ADR-0010). */
    @ArchTest
    static final ArchRule ONLY_THE_MESSAGE_READER_KNOWS_THE_EVENT_CONTRACTS = noClasses()
            .that().resideOutsideOfPackage(API_MESSAGING)
            .should().dependOnClassesThat().resideInAnyPackage(
                    "io.github.egeozdemirr.corebank.contracts", "io.github.egeozdemirr.corebank.contracts.events..");

    @ArchTest
    static final ArchRule ONLY_THE_MESSAGING_ADAPTERS_KNOW_KAFKA = noClasses()
            .that().resideOutsideOfPackages(API_MESSAGING, INFRASTRUCTURE_MESSAGING)
            .should().dependOnClassesThat().resideInAnyPackage("org.apache.kafka..", "org.springframework.kafka..");

    /** Keys and ciphers stay in one package (ADR-0014); everything else sees only the PayloadEncryptor port. */
    @ArchTest
    static final ArchRule ONLY_THE_CRYPTO_ADAPTER_KNOWS_TINK = noClasses()
            .that().resideOutsideOfPackage("..audit.infrastructure.crypto..")
            .should().dependOnClassesThat().resideInAnyPackage("com.google.crypto.tink..");

    /** The chain hash covers the ciphertext, so verifying it needs no key and no cipher (ADR-0014). */
    @ArchTest
    static final ArchRule VERIFICATION_NEEDS_NO_KEY = noClasses()
            .that().resideInAPackage("..audit.domain.verification..")
            .or().haveSimpleName("VerifyAuditChainService")
            .should().dependOnClassesThat().haveSimpleName("PayloadEncryptor")
            .orShould().dependOnClassesThat().resideInAnyPackage("..audit.infrastructure.crypto..");

    /** The trail is written and read with SQL only; an ORM would hide when and how rows are touched. */
    @ArchTest
    static final ArchRule NO_ORM = noClasses().should().dependOnClassesThat()
            .resideInAnyPackage("jakarta.persistence..", "org.hibernate..");

    /** No personal data in a path or a query string (ADR-0019). */
    @ArchTest
    static final ArchRule URL_PARAMETERS_CARRY_NO_PERSONAL_DATA =
            PersonalDataInUrlRules.URL_PARAMETERS_CARRY_NO_PERSONAL_DATA;

    /**
     * This service puts nothing in the logging context, so no JSON line can carry a user id (ADR-0019). A service that
     * needs the context excludes the actor from its lines first, as account-service and transfer-service do.
     */
    @ArchTest
    static final ArchRule NOTHING_USES_THE_LOGGING_CONTEXT = noClasses()
            .should().dependOnClassesThat().haveFullyQualifiedName("org.slf4j.MDC");

    @ArchTest
    static final ArchRule DEPENDENCIES_ARE_CONSTRUCTOR_INJECTED = NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

    /**
     * Time comes only from the injected {@link Clock}: it is UTC, ticks in microseconds like PostgreSQL and can be
     * fixed in tests. Reading the system time directly bypasses all three, and a hash over a finer time would not
     * match its stored copy.
     */
    @ArchTest
    static final ArchRule TIME_COMES_ONLY_FROM_THE_CLOCK = noClasses()
            .should().callMethodWhere(DescribedPredicate.describe(
                    "reads the system time instead of the injected Clock",
                    ArchitectureTest::readsSystemTime));

    @ArchTest
    static final ArchRule ONLY_CONFIGURATION_CREATES_THE_SYSTEM_CLOCK = noClasses()
            .that().resideOutsideOfPackage("..audit.infrastructure.config..")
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
