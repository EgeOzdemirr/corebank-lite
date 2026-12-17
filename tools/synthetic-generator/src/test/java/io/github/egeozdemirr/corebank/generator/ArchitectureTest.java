package io.github.egeozdemirr.corebank.generator;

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
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Guards the layer rules of CLAUDE.md and what makes a run repeatable: the synthetic bank is plain Java, only the
 * contract adapter knows the event contracts, only the Kafka output knows Kafka, and nothing reads the clock or
 * draws from an unseeded source of chance (ADR-0028).
 */
@AnalyzeClasses(packages = "io.github.egeozdemirr.corebank.generator",
        importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String DOMAIN = "..generator.domain..";
    private static final String APPLICATION = "..generator.application..";
    private static final String INFRASTRUCTURE = "..generator.infrastructure..";

    @ArchTest
    static final ArchRule LAYERS_RESPECT_DEPENDENCY_DIRECTION = layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .layer("Application").definedBy(APPLICATION)
            .layer("Domain").definedBy(DOMAIN)
            .layer("Infrastructure").definedBy(INFRASTRUCTURE)
            .whereLayer("Infrastructure").mayNotBeAccessedByAnyLayer()
            .whereLayer("Application").mayOnlyBeAccessedByLayers("Infrastructure")
            .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "Infrastructure");

    @ArchTest
    static final ArchRule DOMAIN_IS_FRAMEWORK_FREE = classes().that().resideInAPackage(DOMAIN)
            .should().onlyDependOnClassesThat().resideInAnyPackage("java..", DOMAIN);

    @ArchTest
    static final ArchRule APPLICATION_KNOWS_ONLY_THE_DOMAIN = classes().that().resideInAPackage(APPLICATION)
            .should().onlyDependOnClassesThat().resideInAnyPackage("java..", DOMAIN, APPLICATION);

    @ArchTest
    static final ArchRule ONLY_THE_CONTRACT_ADAPTER_KNOWS_THE_EVENT_CONTRACTS = noClasses()
            .that().resideOutsideOfPackage("..generator.infrastructure.contract..")
            .should().dependOnClassesThat().resideInAnyPackage("io.github.egeozdemirr.corebank.contracts.events..",
                    "com.networknt..");

    @ArchTest
    static final ArchRule ONLY_THE_OUTPUTS_KNOW_KAFKA = noClasses()
            .that().resideOutsideOfPackages("..generator.infrastructure.output..",
                    "..generator.infrastructure.config..")
            .should().dependOnClassesThat().resideInAnyPackage("org.apache.kafka..", "org.springframework.kafka..");

    @ArchTest
    static final ArchRule DEPENDENCIES_ARE_CONSTRUCTOR_INJECTED = NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

    /** A run depends on its settings only: never on when it happens or on an unseeded draw. */
    @ArchTest
    static final ArchRule NOTHING_READS_THE_CLOCK_OR_UNSEEDED_CHANCE = noClasses()
            .should().callMethodWhere(DescribedPredicate.describe("reads the clock or draws unseeded chance",
                    ArchitectureTest::readsClockOrUnseededChance))
            .orShould().callConstructorWhere(DescribedPredicate.describe("creates an unseeded source of chance",
                    call -> call.getTargetOwner().isEquivalentTo(Random.class)
                            && call.getTarget().getRawParameterTypes().isEmpty()));

    private static final Set<Class<?>> DATE_TIME_TYPES = Set.of(Instant.class, OffsetDateTime.class,
            ZonedDateTime.class, LocalDateTime.class, LocalDate.class, LocalTime.class);

    private static boolean readsClockOrUnseededChance(JavaCall<?> call) {
        return readsTheClock(call) || drawsUnseededChance(call);
    }

    private static boolean readsTheClock(JavaCall<?> call) {
        boolean noArgumentNow = "now".equals(call.getName()) && call.getTarget().getRawParameterTypes().isEmpty()
                && DATE_TIME_TYPES.stream().anyMatch(type -> call.getTargetOwner().isEquivalentTo(type));
        return noArgumentNow || call.getTargetOwner().isEquivalentTo(System.class)
                && Set.of("currentTimeMillis", "nanoTime").contains(call.getName());
    }

    private static boolean drawsUnseededChance(JavaCall<?> call) {
        boolean randomUuid = call.getTargetOwner().isEquivalentTo(UUID.class) && "randomUUID".equals(call.getName());
        boolean mathRandom = call.getTargetOwner().isEquivalentTo(Math.class) && "random".equals(call.getName());
        return randomUuid || mathRandom || call.getTargetOwner().isEquivalentTo(ThreadLocalRandom.class);
    }
}
