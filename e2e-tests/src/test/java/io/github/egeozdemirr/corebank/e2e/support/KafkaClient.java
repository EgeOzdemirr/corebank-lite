package io.github.egeozdemirr.corebank.e2e.support;

import java.io.IOException;
import java.util.UUID;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.images.builder.Transferable;

/**
 * Kafka's own command-line tools in a container on the services' network (ADR-0025), for the tests that check who may
 * connect and what each user may do. Each call writes its client settings to a file of its own in the container; the
 * clients give up within seconds instead of the default minute. Closing it removes the container.
 */
public final class KafkaClient implements AutoCloseable {

    /** The listener the services use; {@link #EXTERNAL_LISTENER} is the host's, reached here at the same port. */
    public static final String INTERNAL_LISTENER = "kafka:19093";
    public static final String EXTERNAL_LISTENER = "kafka:9093";

    private static final String TOOLS = "/opt/kafka/bin/";
    private static final String SCRAM_MECHANISM = "SCRAM-SHA-512";
    private static final String CA = "/etc/kafka/tls/ca.crt";
    private static final String TRUST_THE_CA = "ssl.truststore.type=PEM\nssl.truststore.location=" + CA + "\n";
    private static final String SHORT_TIMEOUTS =
            "default.api.timeout.ms=6000\nrequest.timeout.ms=3000\nmax.block.ms=6000\n";
    private static final String CONNECT_SECONDS = "3";
    private static final String CONSUME_TIMEOUT_MS = "8000";

    private final GenericContainer<?> container;

    private KafkaClient(GenericContainer<?> container) {
        this.container = container;
    }

    /** Starts a client container next to the running environment's Kafka. */
    public static KafkaClient start(CorebankEnvironment environment) {
        GenericContainer<?> container = environment.newKafkaClient();
        container.start();
        return new KafkaClient(container);
    }

    /** Settings of a user logging in with SCRAM-SHA-512 over TLS, as the services do. */
    public static String scram(String user, String password) {
        return "security.protocol=SASL_SSL\nsasl.mechanism=SCRAM-SHA-512\n"
                + "sasl.jaas.config=org.apache.kafka.common.security.scram.ScramLoginModule required username=\""
                + user + "\" password=\"" + password + "\";\n" + TRUST_THE_CA;
    }

    /** Settings of a client that speaks TLS but never authenticates. */
    public static String tlsWithoutCredentials() {
        return "security.protocol=SSL\n" + TRUST_THE_CA;
    }

    public static String plaintext() {
        return "security.protocol=PLAINTEXT\n";
    }

    /** kafka-topics.sh --list: the topics the user may see. */
    public ExecResult listTopics(String listener, String settings) {
        return exec(TOOLS + "kafka-topics.sh", "--bootstrap-server", listener, "--command-config",
                settingsFile(settings), "--list");
    }

    /** Sends one keyed message with kafka-console-producer.sh to the topic. */
    public ExecResult produce(String settings, String topic) {
        return exec("bash", "-c", "echo e2e-key:e2e-value | " + TOOLS + "kafka-console-producer.sh"
                + " --bootstrap-server " + INTERNAL_LISTENER + " --command-config " + settingsFile(settings)
                + " --topic " + topic + " --property parse.key=true --property key.separator=:");
    }

    /** Reads at most one message from the topic's start as a member of the group, waiting a few seconds. */
    public ExecResult consumeOne(String settings, String topic, String group) {
        return exec(TOOLS + "kafka-console-consumer.sh", "--bootstrap-server", INTERNAL_LISTENER,
                "--command-config", settingsFile(settings), "--topic", topic, "--group", group,
                "--from-beginning", "--max-messages", "1", "--timeout-ms", CONSUME_TIMEOUT_MS);
    }

    /** Reads one partition without a group, so that only the right to read the topic itself is asked for. */
    public ExecResult consumeOneWithoutAGroup(String settings, String topic) {
        return exec(TOOLS + "kafka-console-consumer.sh", "--bootstrap-server", INTERNAL_LISTENER,
                "--command-config", settingsFile(settings), "--topic", topic, "--partition", "0",
                "--offset", "earliest", "--max-messages", "1", "--timeout-ms", CONSUME_TIMEOUT_MS);
    }

    /** Reads the topic from its start as a member of the group until no message comes for a few seconds. */
    public ExecResult consumeAll(String settings, String topic, String group) {
        return exec(TOOLS + "kafka-console-consumer.sh", "--bootstrap-server", INTERNAL_LISTENER,
                "--command-config", settingsFile(settings), "--topic", topic, "--group", group,
                "--from-beginning", "--timeout-ms", CONSUME_TIMEOUT_MS);
    }

    /**
     * Deletes the records before the offset from the topic's first partition. Offset 0 deletes nothing, yet needs the
     * same right, so it shows who may delete without touching a record.
     */
    public ExecResult deleteRecordsBefore(String settings, String topic, long offset) {
        String offsets = temporaryFile("offsets", ".json", "{\"version\":1,\"partitions\":[{\"topic\":\"" + topic
                + "\",\"partition\":0,\"offset\":" + offset + "}]}");
        return exec(TOOLS + "kafka-delete-records.sh", "--bootstrap-server", INTERNAL_LISTENER,
                "--command-config", settingsFile(settings), "--offset-json-file", offsets);
    }

    /** The earliest offset each partition of the topic still holds, one {@code topic:partition:offset} per line. */
    public ExecResult earliestOffsets(String settings, String topic) {
        return exec(TOOLS + "kafka-get-offsets.sh", "--bootstrap-server", INTERNAL_LISTENER,
                "--command-config", settingsFile(settings), "--topic", topic, "--time", "earliest");
    }

    /** Removes the user's SCRAM credential, as a recreated broker has none until kafka-init has run (ADR-0025). */
    public ExecResult removeScramUser(String adminSettings, String user) {
        return exec(TOOLS + "kafka-configs.sh", "--bootstrap-server", INTERNAL_LISTENER, "--command-config",
                settingsFile(adminSettings), "--alter", "--entity-type", "users", "--entity-name", user,
                "--delete-config", SCRAM_MECHANISM);
    }

    /** Gives the user its SCRAM credential, as kafka-init does (infra/kafka/init-kafka.sh). */
    public ExecResult addScramUser(String adminSettings, String user, String password) {
        return exec(TOOLS + "kafka-configs.sh", "--bootstrap-server", INTERNAL_LISTENER, "--command-config",
                settingsFile(adminSettings), "--alter", "--entity-type", "users", "--entity-name", user,
                "--add-config", SCRAM_MECHANISM + "=[password=" + password + "]");
    }

    /** Whether a TCP connection to the port of the Kafka container opens at all. */
    public boolean canConnect(String port) {
        return exec("timeout", CONNECT_SECONDS, "bash", "-c", "exec 3<>/dev/tcp/kafka/" + port).getExitCode() == 0;
    }

    @Override
    public void close() {
        container.stop();
    }

    private String settingsFile(String settings) {
        return temporaryFile("client", ".properties", settings + SHORT_TIMEOUTS);
    }

    private String temporaryFile(String name, String extension, String content) {
        String file = "/tmp/" + name + "-" + UUID.randomUUID() + extension;
        container.copyFileToContainer(Transferable.of(content), file);
        return file;
    }

    private ExecResult exec(String... command) {
        try {
            return container.execInContainer(command);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not run " + command[0] + " in the Kafka client", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running " + command[0], exception);
        }
    }
}
