package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.KafkaClient;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.containers.Container.ExecResult;

/**
 * Kafka accepts only TLS with a SCRAM-SHA-512 user (ADR-0025): each service's user with its password is let in and sees
 * its topics; a wrong password, an unknown user, a client without credentials and a plaintext client are refused on
 * every listener; the controller cannot be reached from the network. The clients are Kafka's own command-line tools in
 * a container on the services' network, trusting the development CA as the services do. That every flow of the other
 * end-to-end tests passes shows the services publish and consume over the same listener.
 */
class KafkaSecurityE2EIT {

    /** Every topic of the system starts with it; each service may see some of them (KafkaAccessControlE2EIT). */
    private static final String TOPIC_PREFIX = "banking.";
    private static final String CONTROLLER_PORT = "29093";
    private static final String EXTERNAL_PORT = "9093";
    private static final String AUTHENTICATION_FAILED = "SaslAuthenticationException";
    private static final String SYNTHETIC_GENERATOR = "synthetic-generator";

    private static final CorebankEnvironment ENVIRONMENT = CorebankEnvironment.get();
    private static KafkaClient client;

    @BeforeAll
    static void startClient() {
        client = KafkaClient.start(ENVIRONMENT);
    }

    @AfterAll
    static void stopClient() {
        client.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {CorebankEnvironment.ACCOUNT_SERVICE, CorebankEnvironment.TRANSFER_SERVICE,
            CorebankEnvironment.AUDIT_SERVICE, CorebankEnvironment.NOTIFICATION_SERVICE,
            CorebankEnvironment.OPEN_BANKING_SERVICE})
    void eachServiceUserWithItsPasswordIsLetIn(String service) {
        ExecResult result = client.listTopics(KafkaClient.INTERNAL_LISTENER,
                KafkaClient.scram(service, ENVIRONMENT.kafkaPassword(service)));

        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
        assertThat(result.getStdout()).contains(TOPIC_PREFIX);
    }

    @Test
    void aWrongPasswordIsRefused() {
        ExecResult result = client.listTopics(KafkaClient.INTERNAL_LISTENER,
                KafkaClient.scram(CorebankEnvironment.NOTIFICATION_SERVICE, UUID.randomUUID().toString()));

        assertRefused(result);
        assertThat(result.getStdout() + result.getStderr()).contains(AUTHENTICATION_FAILED);
    }

    /** The synthetic generator's user exists only in the standalone P4 project, never here (ADR-0028). */
    @Test
    void theSyntheticGeneratorHasNoUserHere() {
        ExecResult result = client.listTopics(KafkaClient.INTERNAL_LISTENER,
                KafkaClient.scram(SYNTHETIC_GENERATOR, ENVIRONMENT.kafkaPassword(CorebankEnvironment.AUDIT_SERVICE)));

        assertRefused(result);
        assertThat(result.getStdout() + result.getStderr()).contains(AUTHENTICATION_FAILED);
    }

    @ParameterizedTest
    @ValueSource(strings = {KafkaClient.INTERNAL_LISTENER, KafkaClient.EXTERNAL_LISTENER})
    void aClientWithTlsButWithoutCredentialsIsRefused(String listener) {
        assertRefused(client.listTopics(listener, KafkaClient.tlsWithoutCredentials()));
    }

    @ParameterizedTest
    @ValueSource(strings = {KafkaClient.INTERNAL_LISTENER, KafkaClient.EXTERNAL_LISTENER})
    void noListenerAcceptsPlaintext(String listener) {
        assertRefused(client.listTopics(listener, KafkaClient.plaintext()));
    }

    @Test
    void theControllerListensOnlyInsideKafkasContainer() {
        assertThat(client.canConnect(EXTERNAL_PORT)).as("the check itself reaches an open port").isTrue();
        assertThat(client.canConnect(CONTROLLER_PORT)).isFalse();
    }

    private static void assertRefused(ExecResult result) {
        assertThat(result.getExitCode()).as(result.getStdout()).isNotZero();
        assertThat(result.getStdout()).doesNotContain(TOPIC_PREFIX);
    }
}
