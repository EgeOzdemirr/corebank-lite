package io.github.egeozdemirr.corebank.gateway;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * The gateway holds no business rules (ADR-0015): it is infrastructure only, with no domain, application or API
 * layer of its own. Redis is known by the rate limiter only, Kafka and the event contracts by the recording of refused
 * requests only (ADR-0036), and it runs on the reactive stack only.
 */
@AnalyzeClasses(packages = "io.github.egeozdemirr.corebank.gateway",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String ROOT = "io.github.egeozdemirr.corebank.gateway";
    private static final String INFRASTRUCTURE = "..gateway.infrastructure..";
    private static final String REFUSAL = "..gateway.infrastructure.refusal..";
    private static final String RATE_LIMIT = "..gateway.infrastructure.ratelimit..";

    @ArchTest
    static final ArchRule EVERYTHING_IS_INFRASTRUCTURE = classes()
            .should().resideInAPackage(INFRASTRUCTURE).orShould().resideInAPackage(ROOT);

    @ArchTest
    static final ArchRule ONLY_THE_RATE_LIMITER_KNOWS_REDIS = noClasses()
            .that().resideOutsideOfPackage(RATE_LIMIT)
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.data.redis..", "io.lettuce..");

    @ArchTest
    static final ArchRule ONLY_THE_RECORDING_OF_REFUSALS_KNOWS_KAFKA_AND_CONTRACTS = noClasses()
            .that().resideOutsideOfPackage(REFUSAL)
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.kafka..", "org.apache.kafka..",
                    "io.github.egeozdemirr.corebank.contracts..");

    /** Requests pass through as HTTP; the gateway never calls the services' code. */
    @ArchTest
    static final ArchRule KNOWS_NO_SERVICE = noClasses().should().dependOnClassesThat()
            .resideInAnyPackage("io.github.egeozdemirr.corebank.account..",
                    "io.github.egeozdemirr.corebank.transfer..",
                    "io.github.egeozdemirr.corebank.audit..", "io.github.egeozdemirr.corebank.notification..");

    /** Spring Cloud Gateway runs on WebFlux; a servlet type would block its event loop. */
    @ArchTest
    static final ArchRule REACTIVE_ONLY = noClasses().should().dependOnClassesThat()
            .resideInAnyPackage("jakarta.servlet..", "org.springframework.web.servlet..");

    /**
     * This service puts nothing in the logging context, so no JSON line can carry a user id (ADR-0019). A service that
     * needs the context excludes the actor from its lines first, as account-service and transfer-service do.
     */
    @ArchTest
    static final ArchRule NOTHING_USES_THE_LOGGING_CONTEXT = noClasses()
            .should().dependOnClassesThat().haveFullyQualifiedName("org.slf4j.MDC");

    @ArchTest
    static final ArchRule DEPENDENCIES_ARE_CONSTRUCTOR_INJECTED = NO_CLASSES_SHOULD_USE_FIELD_INJECTION;
}
