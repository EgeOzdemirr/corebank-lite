package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.images.builder.Transferable;

/**
 * Kafka accepts only TLS with a SCRAM-SHA-512 user (ADR-0025): each service's user with its password reads the
 * topics; a wrong password, an unknown user, a client without credentials and a plaintext client are refused on every
 * listener; the controller cannot be reached from the network. The clients are Kafka's own command-line tools in a
 * container on the services' network, trusting the development CA as the services do. That every flow of the other
 * end-to-end tests passes shows the services publish and consume over the same listener.
 */
class KafkaSecurityE2EIT {

    private static final String TOPIC = "banking.transfers.posted.v1";
    private static final String TOOLS = "/opt/kafka/bin/";
    private static final String CA = "/etc/kafka/tls/ca.crt";
    /** The listener for the host; inside the network it is reached at the same port. */
    private static final String EXTERNAL_LISTENER = "kafka:9093";
    private static final String CONTROLLER_PORT = "29093";
    /** Fail within seconds instead of the clients' default minute. */
    private static final String SHORT_TIMEOUTS = "default.api.timeout.ms=6000\nrequest.timeout.ms=3000\n";
    private static final String AUTHENTICATION_FAILED = "SaslAuthenticationException";

    private static final CorebankEnvironment ENVIRONMENT = CorebankEnvironment.get();
    private static GenericContainer<?> client;

    @BeforeAll
    static void startClient() {
        client = ENVIRONMENT.newKafkaClient();
        client.start();
    }

    @AfterAll
    static void stopClient() {
        client.stop();
    }

    @ParameterizedTest
    @ValueSource(strings = {CorebankEnvironment.ACCOUNT_SERVICE, CorebankEnvironment.TRANSFER_SERVICE,
            CorebankEnvironment.AUDIT_SERVICE, CorebankEnvironment.NOTIFICATION_SERVICE})
    void eachServiceUserWithItsPasswordReadsTheTopics(String service) {
        ExecResult result = listTopics(ENVIRONMENT.kafkaInternalListener(),
                scram(service, ENVIRONMENT.kafkaPassword(service)));

        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
        assertThat(result.getStdout()).contains(TOPIC);
    }

    @Test
    void aWrongPasswordIsRefused() {
        ExecResult result = listTopics(ENVIRONMENT.kafkaInternalListener(),
                scram(CorebankEnvironment.NOTIFICATION_SERVICE, UUID.randomUUID().toString()));

        assertRefused(result);
        assertThat(result.getStdout() + result.getStderr()).contains(AUTHENTICATION_FAILED);
    }

    @Test
    void anUnknownUserIsRefused() {
        ExecResult result = listTopics(ENVIRONMENT.kafkaInternalListener(),
                scram("aml-monitor", ENVIRONMENT.kafkaPassword(CorebankEnvironment.AUDIT_SERVICE)));

        assertRefused(result);
        assertThat(result.getStdout() + result.getStderr()).contains(AUTHENTICATION_FAILED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"kafka:19093", EXTERNAL_LISTENER})
    void aClientWithTlsButWithoutCredentialsIsRefused(String listener) {
        assertRefused(listTopics(listener, "security.protocol=SSL\nssl.truststore.type=PEM\n"
                + "ssl.truststore.location=" + CA + "\n"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"kafka:19093", EXTERNAL_LISTENER})
    void noListenerAcceptsPlaintext(String listener) {
        assertRefused(listTopics(listener, "security.protocol=PLAINTEXT\n"));
    }

    @Test
    void theControllerListensOnlyInsideKafkasContainer() {
        assertThat(canConnect("9093")).as("the check itself reaches an open port").isTrue();
        assertThat(canConnect(CONTROLLER_PORT)).isFalse();
    }

    private static String scram(String user, String password) {
        return "security.protocol=SASL_SSL\nsasl.mechanism=SCRAM-SHA-512\n"
                + "sasl.jaas.config=org.apache.kafka.common.security.scram.ScramLoginModule required username=\""
                + user + "\" password=\"" + password + "\";\n"
                + "ssl.truststore.type=PEM\nssl.truststore.location=" + CA + "\n";
    }

    /** Lists the topics with kafka-topics.sh, connecting with the given client settings. */
    private static ExecResult listTopics(String listener, String settings) {
        String file = "/tmp/client-" + UUID.randomUUID() + ".properties";
        client.copyFileToContainer(Transferable.of(settings + SHORT_TIMEOUTS), file);
        return exec(TOOLS + "kafka-topics.sh", "--bootstrap-server", listener, "--command-config", file, "--list");
    }

    private static boolean canConnect(String port) {
        return exec("timeout", "3", "bash", "-c", "exec 3<>/dev/tcp/kafka/" + port).getExitCode() == 0;
    }

    private static void assertRefused(ExecResult result) {
        assertThat(result.getExitCode()).as(result.getStdout()).isNotZero();
        assertThat(result.getStdout()).doesNotContain(TOPIC);
    }

    private static ExecResult exec(String... command) {
        try {
            return client.execInContainer(command);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not run " + command[0] + " in the Kafka client", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running " + command[0], exception);
        }
    }
}
