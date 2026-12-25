package io.github.egeozdemirr.corebank.itgc;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import java.net.URI;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.stream.Stream;
import org.apache.kafka.clients.admin.Admin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;

/**
 * A rule that finds nothing in the service proves little unless it finds what it forbids: each breach below is found
 * by its rule, and reading is allowed. Keycloak's client is not on the class path, so its rule has no example here.
 */
class IndependenceRulesTest {

    private static final URI CONTROLLED_SYSTEM = URI.create("http://controlled.test");

    @ParameterizedTest
    @MethodSource("breaches")
    void everyBreachIsFound(ArchRule rule, Class<?> breach) {
        assertThat(rule.evaluate(only(breach)).hasViolation()).as(breach.getSimpleName()).isTrue();
    }

    @Test
    void readingAnotherSystemIsAllowed() {
        assertThat(IndependenceRules.ALL).noneMatch(rule -> rule.evaluate(only(ReadsOverHttp.class)).hasViolation());
    }

    private static Stream<Arguments> breaches() {
        return Stream.of(
                Arguments.of(IndependenceRules.HTTP_CALLS_ONLY_READ, PostsWithRestClient.class),
                Arguments.of(IndependenceRules.HTTP_CALLS_ONLY_READ, DeletesWithRestClient.class),
                Arguments.of(IndependenceRules.HTTP_CALLS_ONLY_READ, PutsWithTheJdkClient.class),
                Arguments.of(IndependenceRules.NO_OTHER_HTTP_CLIENT, UsesRestTemplate.class),
                Arguments.of(IndependenceRules.ONLY_PERSISTENCE_KNOWS_THE_DATABASE, UsesADatabase.class),
                Arguments.of(IndependenceRules.NOTHING_PUBLISHES_TO_OR_ADMINISTERS_KAFKA, PublishesToKafka.class),
                Arguments.of(IndependenceRules.NOTHING_PUBLISHES_TO_OR_ADMINISTERS_KAFKA, AdministersKafka.class));
    }

    private static JavaClasses only(Class<?> type) {
        return new ClassFileImporter().importClasses(type);
    }

    private static final class ReadsOverHttp {

        String read(RestClient client) {
            return client.get().uri(CONTROLLED_SYSTEM).retrieve().body(String.class);
        }
    }

    private static final class PostsWithRestClient {

        void write(RestClient client) {
            client.post().uri(CONTROLLED_SYSTEM).retrieve().toBodilessEntity();
        }
    }

    private static final class DeletesWithRestClient {

        void write(RestClient client) {
            client.delete().uri(CONTROLLED_SYSTEM).retrieve().toBodilessEntity();
        }
    }

    private static final class PutsWithTheJdkClient {

        HttpRequest write() {
            return HttpRequest.newBuilder(CONTROLLED_SYSTEM).PUT(HttpRequest.BodyPublishers.noBody()).build();
        }
    }

    private static final class UsesRestTemplate {

        void write(RestTemplate client) {
            client.delete(CONTROLLED_SYSTEM);
        }
    }

    private static final class PublishesToKafka {

        void write(KafkaOperations<String, String> kafka) {
            kafka.send("banking.transfers.posted.v1", "forged");
        }
    }

    private static final class AdministersKafka {

        void write(Admin kafka) {
            kafka.deleteTopics(List.of("banking.transfers.posted.v1"));
        }
    }

    private static final class UsesADatabase {

        int write(JdbcClient jdbc) {
            return jdbc.sql("DELETE FROM transfer").update();
        }
    }
}
