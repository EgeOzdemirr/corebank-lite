package io.github.egeozdemirr.corebank.e2e.support;

import io.github.egeozdemirr.corebank.e2e.probe.AccessProbe;
import io.github.egeozdemirr.corebank.e2e.probe.AccessProbe.Action;
import io.github.egeozdemirr.corebank.e2e.probe.AccessProbe.Answer;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Locale;
import org.testcontainers.containers.GenericContainer;

/**
 * Tries what Kafka's users may do (ADR-0025), each try with the credentials of the user it is about. All of them run
 * in one process, {@link AccessProbe}, in a container on the services' network. Closing it removes the container.
 */
public final class KafkaAccess implements AutoCloseable {

    /** The clients give up within seconds instead of the default minutes. */
    private static final String SHORT_TIMEOUTS = """
            default.api.timeout.ms=6000
            request.timeout.ms=3000
            max.block.ms=6000
            delivery.timeout.ms=6000
            """;

    private final CorebankEnvironment environment;
    private final GenericContainer<?> container;
    private final HttpClient http = HttpClient.newHttpClient();

    private KafkaAccess(CorebankEnvironment environment, GenericContainer<?> container) {
        this.environment = environment;
        this.container = container;
    }

    public static KafkaAccess start(CorebankEnvironment environment) {
        GenericContainer<?> container = environment.newKafkaAccessProbe();
        container.start();
        return new KafkaAccess(environment, container);
    }

    public Attempt produce(String user, String topic) {
        return attempt(user, Action.PRODUCE, topic, "");
    }

    public Attempt consume(String user, String topic, String group) {
        return attempt(user, Action.CONSUME, topic, group);
    }

    /** Asks for the right to read the topic itself only. */
    public Attempt consumeWithoutAGroup(String user, String topic) {
        return attempt(user, Action.CONSUME_WITHOUT_A_GROUP, topic, "");
    }

    /** Deletes nothing, yet needs the right to delete the topic's records. */
    public Attempt deleteRecords(String user, String topic) {
        return attempt(user, Action.DELETE_RECORDS, topic, "");
    }

    @Override
    public void close() {
        http.close();
        container.stop();
    }

    private Attempt attempt(String user, Action action, String topic, String group) {
        String settings = KafkaClient.scram(user, environment.kafkaPassword(user)) + SHORT_TIMEOUTS
                + "bootstrap.servers=" + KafkaClient.INTERNAL_LISTENER + "\n"
                + AccessProbe.TOPIC + "=" + topic + "\n" + AccessProbe.GROUP + "=" + group + "\n";
        String[] reply = post(action, settings).split("\n", 2);
        return new Attempt(user, action, topic, group, Answer.valueOf(reply[0]), reply.length > 1 ? reply[1] : "");
    }

    private String post(Action action, String settings) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://" + container.getHost() + ":"
                + container.getMappedPort(AccessProbe.PORT) + "/" + action))
                .POST(HttpRequest.BodyPublishers.ofString(settings)).build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString()).body();
        } catch (IOException exception) {
            throw new IllegalStateException("The access probe did not answer", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while the access probe tried " + action, exception);
        }
    }

    /** One try and what came of it; as a text it names the user, the right and the topic, never a password. */
    public record Attempt(String user, Action action, String topic, String group, Answer answer, String reason) {

        @Override
        public String toString() {
            return "User:" + user + " " + action.name().toLowerCase(Locale.ROOT).replace('_', ' ') + " " + topic
                    + (group.isEmpty() ? "" : " in group " + group) + (reason.isEmpty() ? "" : " (" + reason + ")");
        }
    }
}
