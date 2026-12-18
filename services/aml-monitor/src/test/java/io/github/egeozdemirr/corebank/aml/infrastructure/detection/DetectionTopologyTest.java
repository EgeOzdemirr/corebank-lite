package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.test.TestRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.support.KafkaHeaders;
import tools.jackson.databind.json.JsonMapper;

/** The front of detection without a broker, in event time (ADR-0028): what passes, once, and what is dead-lettered. */
@ExtendWith(OutputCaptureExtension.class)
class DetectionTopologyTest {

    private static final String POSTED = EventCatalog.TRANSFER_POSTED_V1.topic();
    private static final String OPENED = EventCatalog.ACCOUNT_OPENED_V1.topic();
    private static final String DEAD_LETTERS = "banking.dlt.aml-monitor";
    /** Where the test sends what detection passes on; rules attach there in the service. */
    private static final String MONITORED = "test.monitored-events";
    private static final Duration WINDOW = Duration.ofDays(8);
    /** When the relay published: later than the event happened, as always. Kafka keeps milliseconds. */
    private static final Instant PUBLISHED_AT = TestMessages.OCCURRED_AT.plusSeconds(90).truncatedTo(ChronoUnit.MILLIS);

    @TempDir
    private Path stateDirectory;

    private final Counter deadLettered = DeadLetters.counter(new SimpleMeterRegistry());
    private TopologyTestDriver driver;
    private TestInputTopic<String, String> posted;
    private TestInputTopic<String, String> opened;
    private TestOutputTopic<String, String> monitored;
    private TestOutputTopic<String, byte[]> deadLetters;

    @BeforeEach
    void startTopology() {
        StreamsBuilder builder = new StreamsBuilder();
        new DetectionTopology(new EventEnvelopeReader(JsonMapper.builder().build()),
                new DetectionProperties(DEAD_LETTERS, WINDOW), deadLettered, DetectionStores.PERSISTENT)
                .monitoredEvents(builder)
                .mapValues(event -> event.eventType() + " " + event.eventId())
                .to(MONITORED, Produced.with(Serdes.String(), Serdes.String()));
        Properties settings = new Properties();
        settings.put(StreamsConfig.APPLICATION_ID_CONFIG, "corebank.aml-monitor.detection-test");
        settings.put(StreamsConfig.STATE_DIR_CONFIG, stateDirectory.toString());
        driver = new TopologyTestDriver(builder.build(), settings);
        posted = driver.createInputTopic(POSTED, new StringSerializer(), new StringSerializer());
        opened = driver.createInputTopic(OPENED, new StringSerializer(), new StringSerializer());
        monitored = driver.createOutputTopic(MONITORED, new StringDeserializer(), new StringDeserializer());
        deadLetters = driver.createOutputTopic(DEAD_LETTERS, new StringDeserializer(), new ByteArrayDeserializer());
    }

    @AfterEach
    void stopTopology() {
        driver.close();
    }

    @Test
    void monitoredEvent_passesInTheTimeItHappened_underItsAccount() {
        UUID eventId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        posted.pipeInput(record(accountId, TestMessages.transferPosted(eventId, accountId, TestMessages.OCCURRED_AT),
                eventId));

        TestRecord<String, String> passed = monitored.readRecord();
        assertThat(passed.key()).isEqualTo(accountId.toString());
        assertThat(passed.value()).isEqualTo("TransferPosted " + eventId);
        assertThat(passed.getRecordTime()).isEqualTo(TestMessages.OCCURRED_AT.truncatedTo(ChronoUnit.MILLIS));
        assertThat(deadLetters.isEmpty()).isTrue();
    }

    @Test
    void openedAccount_isMonitoredToo() {
        UUID eventId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        opened.pipeInput(record(accountId, TestMessages.accountOpened(eventId, accountId, TestMessages.OCCURRED_AT),
                eventId));

        assertThat(monitored.readValue()).isEqualTo("AccountOpened " + eventId);
    }

    @Test
    void eventDeliveredTwice_passesOnce() {
        UUID eventId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        String message = TestMessages.transferPosted(eventId, accountId, TestMessages.OCCURRED_AT);

        posted.pipeInput(record(accountId, message, eventId));
        posted.pipeInput(new TestRecord<>(accountId.toString(), message, eventIdHeader(eventId),
                PUBLISHED_AT.plus(Duration.ofHours(1))));

        assertThat(monitored.readValuesToList()).containsExactly("TransferPosted " + eventId);
    }

    /** The relay can repeat an event after later ones of its account, within the topics' retention. */
    @Test
    void eventRepeatedAfterLaterEvents_isStillRecognised() {
        UUID repeated = UUID.randomUUID();
        UUID later = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        String first = TestMessages.transferPosted(repeated, accountId, TestMessages.OCCURRED_AT);

        posted.pipeInput(record(accountId, first, repeated));
        posted.pipeInput(record(accountId, TestMessages.transferPosted(later, accountId,
                TestMessages.OCCURRED_AT.plus(Duration.ofDays(6))), later));
        posted.pipeInput(record(accountId, first, repeated));

        assertThat(monitored.readValuesToList()).containsExactly("TransferPosted " + repeated,
                "TransferPosted " + later);
    }

    @Test
    void differentEventsAtTheSameTime_bothPass() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        posted.pipeInput(record(accountId, TestMessages.transferPosted(first, accountId, TestMessages.OCCURRED_AT),
                first));
        posted.pipeInput(record(accountId, TestMessages.transferPosted(second, accountId, TestMessages.OCCURRED_AT),
                second));

        assertThat(monitored.readValuesToList()).containsExactly("TransferPosted " + first,
                "TransferPosted " + second);
    }

    @Test
    void invalidEvent_goesUnchangedToTheDeadLetterTopic_namingWhereItCameFrom(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        String wrongType = TestMessages.accountOpened(eventId, accountId, TestMessages.OCCURRED_AT);

        posted.pipeInput(record(accountId, wrongType, eventId));

        TestRecord<String, byte[]> deadLetter = deadLetters.readRecord();
        assertThat(deadLetter.key()).isEqualTo(accountId.toString());
        assertThat(new String(deadLetter.value(), StandardCharsets.UTF_8)).isEqualTo(wrongType);
        Headers headers = deadLetter.headers();
        assertThat(text(headers, DeadLetters.EVENT_ID_HEADER)).isEqualTo(eventId.toString());
        assertThat(text(headers, KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo(POSTED);
        assertThat(headers.lastHeader(KafkaHeaders.DLT_ORIGINAL_PARTITION).value())
                .isEqualTo(ByteBuffer.allocate(Integer.BYTES).putInt(0).array());
        assertThat(headers.lastHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET).value())
                .isEqualTo(ByteBuffer.allocate(Long.BYTES).putLong(0).array());
        assertThat(text(headers, KafkaHeaders.DLT_EXCEPTION_FQCN)).isEqualTo(InvalidEventException.class.getName());
        assertThat(text(headers, KafkaHeaders.DLT_EXCEPTION_MESSAGE)).contains("EVENT_TYPE_MISMATCH");
        assertThat(monitored.isEmpty()).isTrue();
        assertThat(deadLettered.count()).isOne();
        assertThat(output.getOut()).contains("ERROR", "eventId=" + eventId, "topic=" + POSTED,
                "errorType=InvalidEventException/EVENT_TYPE_MISMATCH");
        assertNoMessageContent(output);
    }

    @Test
    void unreadableMessage_isDeadLettered_inTheTimeKafkaGaveIt(CapturedOutput output) {
        UUID accountId = UUID.randomUUID();
        String malformed = "{\"sourceIban\":\"" + TestMessages.SOURCE_IBAN + "\"";

        posted.pipeInput(new TestRecord<>(accountId.toString(), malformed, new RecordHeaders(), PUBLISHED_AT));

        TestRecord<String, byte[]> deadLetter = deadLetters.readRecord();
        assertThat(new String(deadLetter.value(), StandardCharsets.UTF_8)).isEqualTo(malformed);
        assertThat(deadLetter.getRecordTime()).isEqualTo(PUBLISHED_AT);
        assertThat(output.getOut()).contains("eventId=unknown", "errorType=InvalidEventException/MALFORMED_JSON");
        assertNoMessageContent(output);
    }

    @Test
    void eventOfAnotherSchemaVersion_isDeadLettered(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        posted.pipeInput(record(accountId, TestMessages.withEnvelopeField(
                TestMessages.transferPosted(eventId, accountId, TestMessages.OCCURRED_AT), "schemaVersion", 2),
                eventId));

        assertThat(deadLetters.readRecord()).isNotNull();
        assertThat(output.getOut()).contains("errorType=InvalidEventException/SCHEMA_VERSION_MISMATCH");
    }

    @Test
    void eventWithoutATime_isDeadLettered(CapturedOutput output) {
        UUID eventId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        posted.pipeInput(record(accountId, TestMessages.withEnvelopeField(
                TestMessages.transferPosted(eventId, accountId, TestMessages.OCCURRED_AT), "occurredAt", null),
                eventId));

        assertThat(deadLetters.readRecord().getRecordTime()).isEqualTo(PUBLISHED_AT);
        assertThat(output.getOut()).contains("errorType=InvalidEventException/MISSING_FIELD");
        assertThat(monitored.isEmpty()).isTrue();
    }

    /** The header is producer input: only a UUID is logged from it. */
    @Test
    void deadLetterLine_neverQuotesAMalformedEventIdHeader(CapturedOutput output) {
        UUID accountId = UUID.randomUUID();
        Headers smuggling = new RecordHeaders().add(DeadLetters.EVENT_ID_HEADER,
                TestMessages.BENEFICIARY_NAME.getBytes(StandardCharsets.UTF_8));

        posted.pipeInput(new TestRecord<>(accountId.toString(), "not json", smuggling, PUBLISHED_AT));

        assertThat(output.getOut()).contains("eventId=unknown");
        assertNoMessageContent(output);
    }

    private static TestRecord<String, String> record(UUID accountId, String message, UUID eventId) {
        return new TestRecord<>(accountId.toString(), message, eventIdHeader(eventId), PUBLISHED_AT);
    }

    private static Headers eventIdHeader(UUID eventId) {
        return new RecordHeaders().add(DeadLetters.EVENT_ID_HEADER,
                eventId.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String text(Headers headers, String name) {
        return new String(headers.lastHeader(name).value(), StandardCharsets.UTF_8);
    }

    private static void assertNoMessageContent(CapturedOutput output) {
        TestMessages.PERSONAL_DATA.forEach(value -> assertThat(output.getAll()).doesNotContain(value));
    }
}
