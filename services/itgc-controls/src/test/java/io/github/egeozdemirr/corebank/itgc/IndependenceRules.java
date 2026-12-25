package io.github.egeozdemirr.corebank.itgc;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The service writes nowhere but to its own database (ADR-0033): whoever tests a system and can also change it is not
 * independent of it. The realm's rights and Kafka's access lists refuse such a write too; these rules keep the code
 * from ever trying. {@link IndependenceRulesTest} shows that each of them finds what it forbids.
 */
final class IndependenceRules {

    private static final String DEAD_LETTERS =
            "io.github.egeozdemirr.corebank.itgc.infrastructure.evidence.DeadLetterConfig";
    private static final String PERSISTENCE = "..itgc.infrastructure.persistence..";
    private static final List<String> HTTP_CLIENT_PACKAGES = List.of("org.springframework.web.client",
            "org.springframework.web.reactive.function.client", "java.net.http");
    /** What an HTTP client sends another method than GET with, in lower case. */
    private static final Set<String> WRITING_METHODS = Set.of("post", "put", "patch", "delete", "method");

    /** The only database is the service's own: its role may connect to no other (ADR-0029). */
    static final ArchRule ONLY_PERSISTENCE_KNOWS_THE_DATABASE = noClasses()
            .that().resideOutsideOfPackage(PERSISTENCE)
            .should().dependOnClassesThat().resideInAnyPackage("java.sql..", "javax.sql..",
                    "org.springframework.jdbc..", "org.postgresql..");

    /** Other systems are read over HTTP with GET. */
    static final ArchRule HTTP_CALLS_ONLY_READ = noClasses()
            .should().callMethodWhere(describe("sends another HTTP method than GET",
                    IndependenceRules::sendsAWritingMethod));

    /** HTTP clients whose writes the rule above would not see. */
    static final ArchRule NO_OTHER_HTTP_CLIENT = noClasses()
            .should().dependOnClassesThat().haveFullyQualifiedName("org.springframework.web.client.RestTemplate")
            .orShould().dependOnClassesThat().haveFullyQualifiedName("java.net.HttpURLConnection")
            .orShould().dependOnClassesThat().resideInAPackage("org.springframework.web.service..");

    /**
     * Topics are read by consumers; what the service publishes about itself goes through its outbox (ADR-0007). Only
     * the error handler sends events it cannot read to the service's own dead-letter topic (ADR-0010), and Kafka gives
     * the service no right to write to a topic it tests.
     */
    static final ArchRule NOTHING_PUBLISHES_TO_OR_ADMINISTERS_KAFKA = noClasses()
            .that().doNotHaveFullyQualifiedName(DEAD_LETTERS)
            .should().dependOnClassesThat().resideInAnyPackage("org.apache.kafka.clients.producer..",
                    "org.apache.kafka.clients.admin..", "org.apache.kafka.streams..")
            .orShould().dependOnClassesThat().haveNameMatching(
                    "org\\.springframework\\.kafka\\.core\\.(Kafka(Template|Operations|Admin.*)|.*ProducerFactory)");

    /** The administration clients can write, and the internal gRPC APIs post transfers and ledger entries. */
    static final ArchRule NO_ADMINISTRATION_CLIENT_AND_NO_INTERNAL_API = noClasses()
            .should().dependOnClassesThat().resideInAnyPackage("org.keycloak..", "io.grpc..",
                    "io.github.egeozdemirr.corebank.contracts.grpc..");

    static final List<ArchRule> ALL = List.of(ONLY_PERSISTENCE_KNOWS_THE_DATABASE, HTTP_CALLS_ONLY_READ,
            NO_OTHER_HTTP_CLIENT, NOTHING_PUBLISHES_TO_OR_ADMINISTERS_KAFKA,
            NO_ADMINISTRATION_CLIENT_AND_NO_INTERNAL_API);

    private IndependenceRules() {
    }

    private static boolean sendsAWritingMethod(JavaCall<?> call) {
        JavaClass client = call.getTargetOwner();
        return HTTP_CLIENT_PACKAGES.contains(client.getPackageName())
                && WRITING_METHODS.contains(call.getName().toLowerCase(Locale.ROOT));
    }
}
