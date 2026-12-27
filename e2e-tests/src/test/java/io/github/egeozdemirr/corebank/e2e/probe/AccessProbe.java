package io.github.egeozdemirr.corebank.e2e.probe;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.StringReader;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.RecordsToDelete;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.AuthorizationException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;

/**
 * Tries things on Kafka as any of its users, all in one process: Kafka's command-line tools start a JVM for each try,
 * which took the access tests minutes. It runs in a container on the services' network, with the libraries of the Kafka
 * image, so it uses nothing but them and the JDK.
 *
 * <p>Each request is one try. Its body holds the client settings of one user, as a settings file of the tools would,
 * and a client is made of them for this try only: no login is ever shared between two tries.
 */
public final class AccessProbe {

    public static final int PORT = 8080;
    public static final String TOPIC = "topic";
    public static final String GROUP = "group";

    private static final Duration ANSWER_WITHIN = Duration.ofSeconds(8);
    private static final Duration POLL = Duration.ofMillis(500);
    private static final int HTTP_OK = 200;

    private AccessProbe() {
    }

    /** What is tried; the name is the request's path. */
    public enum Action {
        /** Sends one keyed message. */
        PRODUCE,
        /** Reads the topic from its start as a member of a group. */
        CONSUME,
        /** Reads one partition without a group, so that only the right to read the topic itself is asked for. */
        CONSUME_WITHOUT_A_GROUP,
        /** Deletes the records before offset 0: none, yet it needs the right to delete. */
        DELETE_RECORDS
    }

    public enum Answer {
        ALLOWED,
        /** Kafka said that this user may not. */
        REFUSED,
        /** It went wrong for any other reason, which says nothing about the user's rights. */
        FAILED
    }

    /** One try with a user's client settings; it returns if Kafka let the user. */
    @FunctionalInterface
    private interface Try {

        void with(Properties settings, String topic);
    }

    public static void main(String[] arguments) throws IOException {
        Map<Action, Try> tries = Map.of(
                Action.PRODUCE, AccessProbe::produce,
                Action.CONSUME, AccessProbe::consume,
                Action.CONSUME_WITHOUT_A_GROUP, AccessProbe::consumeWithoutAGroup,
                Action.DELETE_RECORDS, AccessProbe::deleteRecords);
        HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
        tries.forEach((action, attempt) ->
                server.createContext("/" + action, exchange -> answer(exchange, attempt)));
        server.start();
    }

    private static void answer(HttpExchange exchange, Try attempt) throws IOException {
        try (exchange) {
            Properties settings = new Properties();
            settings.load(new StringReader(
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            byte[] answer = answerTo(attempt, settings).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(HTTP_OK, answer.length);
            exchange.getResponseBody().write(answer);
        }
    }

    /** The answer, and on the next line the reason if it is not {@link Answer#ALLOWED}. */
    private static String answerTo(Try attempt, Properties settings) {
        try {
            attempt.with(settings, settings.remove(TOPIC).toString());
            return Answer.ALLOWED.name();
        } catch (KafkaException exception) {
            Throwable reason = Objects.requireNonNullElse(exception.getCause(), exception);
            Answer answer = reason instanceof AuthorizationException ? Answer.REFUSED : Answer.FAILED;
            return answer + "\n" + reason;
        }
    }

    private static void produce(Properties settings, String topic) {
        try (KafkaProducer<String, String> producer =
                     new KafkaProducer<>(settings, new StringSerializer(), new StringSerializer())) {
            await(producer.send(new ProducerRecord<>(topic, "e2e-key", "e2e-value")));
        }
    }

    private static void consume(Properties settings, String topic) {
        settings.put("group.id", settings.remove(GROUP));
        try (KafkaConsumer<String, String> consumer = consumer(settings)) {
            consumer.subscribe(List.of(topic));
            awaitAFetch(consumer);
        }
    }

    private static void consumeWithoutAGroup(Properties settings, String topic) {
        settings.put("enable.auto.commit", "false");
        TopicPartition partition = new TopicPartition(topic, 0);
        try (KafkaConsumer<String, String> consumer = consumer(settings)) {
            consumer.assign(List.of(partition));
            consumer.seekToBeginning(List.of(partition));
            awaitAFetch(consumer);
        }
    }

    private static KafkaConsumer<String, String> consumer(Properties settings) {
        settings.put("auto.offset.reset", "earliest");
        settings.put("max.poll.records", "1");
        return new KafkaConsumer<>(settings, new StringDeserializer(), new StringDeserializer());
    }

    /**
     * The topic may be empty, so a message cannot be waited for. An answered fetch shows the right to read just as
     * well: Kafka refuses the fetch, not only the messages. A refusal in an answer comes out of the poll after it, so
     * one more poll has to pass.
     */
    private static void awaitAFetch(KafkaConsumer<String, String> consumer) {
        Instant deadline = Instant.now().plus(ANSWER_WITHIN);
        while (Instant.now().isBefore(deadline)) {
            boolean answered = hasFetched(consumer);
            if (!consumer.poll(POLL).isEmpty() || answered) {
                return;
            }
        }
        throw new KafkaException("No fetch was answered within " + ANSWER_WITHIN);
    }

    private static boolean hasFetched(KafkaConsumer<String, String> consumer) {
        return consumer.metrics().entrySet().stream()
                .filter(metric -> "fetch-total".equals(metric.getKey().name()))
                .anyMatch(metric -> ((Number) metric.getValue().metricValue()).longValue() > 0);
    }

    private static void deleteRecords(Properties settings, String topic) {
        try (Admin admin = Admin.create(settings)) {
            await(admin.deleteRecords(Map.of(new TopicPartition(topic, 0), RecordsToDelete.beforeOffset(0))).all());
        }
    }

    private static void await(Future<?> answer) {
        try {
            answer.get();
        } catch (ExecutionException exception) {
            throw new KafkaException(exception.getCause());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new KafkaException(exception);
        }
    }
}
