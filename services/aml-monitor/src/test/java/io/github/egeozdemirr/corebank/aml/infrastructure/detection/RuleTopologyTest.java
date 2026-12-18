package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.detection.Detector;
import io.github.egeozdemirr.corebank.aml.domain.detection.TransactionRules;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.test.TestRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The rules on the whole topology, without a broker (ADR-0028): events in, {@code AmlAlertRaised} events out. */
class RuleTopologyTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ALERTS = EventCatalog.AML_ALERT_RAISED_V1.topic();
    private static final Instant START = Instant.parse("2026-11-02T08:00:00Z");

    @TempDir
    private Path stateDirectory;

    private final ContractSchemaValidator contracts = new ContractSchemaValidator();
    private SimpleMeterRegistry meters;
    private TopologyTestDriver driver;
    private TestInputTopic<String, String> posted;
    private TestInputTopic<String, String> opened;
    private TestOutputTopic<String, String> alerts;

    @BeforeEach
    void startTopology() {
        meters = new SimpleMeterRegistry();
        StreamsBuilder builder = new StreamsBuilder();
        DetectionTopology front = new DetectionTopology(new EventEnvelopeReader(JSON),
                new DetectionProperties("banking.dlt.aml-monitor", Duration.ofDays(8)),
                DeadLetters.counter(new SimpleMeterRegistry()), DetectionStores.PERSISTENT);
        Detector detector = new Detector(TransactionRules.inForce(TestRules.firstVersions()));
        new RuleTopology(detector, new AlertMessages(JSON), new StateJson(JSON), DetectionStores.PERSISTENT,
                LateOpeningMetrics.register(meters, detector)).raiseAlerts(builder, front.monitoredEvents(builder));
        Properties settings = new Properties();
        settings.put(StreamsConfig.APPLICATION_ID_CONFIG, "corebank.aml-monitor.detection-test");
        settings.put(StreamsConfig.STATE_DIR_CONFIG, stateDirectory.toString());
        driver = new TopologyTestDriver(builder.build(), settings);
        posted = driver.createInputTopic(EventCatalog.TRANSFER_POSTED_V1.topic(), new StringSerializer(),
                new StringSerializer());
        opened = driver.createInputTopic(EventCatalog.ACCOUNT_OPENED_V1.topic(), new StringSerializer(),
                new StringSerializer());
        alerts = driver.createOutputTopic(ALERTS, new StringDeserializer(), new StringDeserializer());
    }

    @AfterEach
    void stopTopology() {
        driver.close();
    }

    @Test
    void structuring_raisesOneAlertOnTheSourceAccount_thatFollowsTheContract() {
        UUID account = UUID.randomUUID();
        List<UUID> events = List.of(transfer(account, UUID.randomUUID(), "46000.00", hours(0)),
                transfer(account, UUID.randomUUID(), "47000.00", hours(5)),
                transfer(account, UUID.randomUUID(), "48000.00", hours(10)));

        TestRecord<String, String> alert = alerts.readRecord();

        assertThat(alert.key()).isEqualTo(account.toString());
        assertThat(contracts.validate(EventCatalog.AML_ALERT_RAISED_V1, alert.value())).isEmpty();
        JsonNode event = JSON.readTree(alert.value());
        JsonNode payload = event.get("payload");
        assertThat(payload.get("ruleId").stringValue()).isEqualTo("R01");
        assertThat(payload.get("ruleVersion").intValue()).isEqualTo(1);
        assertThat(payload.get("parameterDigest").stringValue())
                .isEqualTo(TestRules.structuring(1, "1.00").digest().hex());
        assertThat(ids(payload, "triggeringEventIds")).containsExactlyElementsOf(events);
        assertThat(payload.get("totalAmount").get("amount").stringValue()).isEqualTo("141000.00");
        assertThat(payload.get("score").stringValue()).isEqualTo("1.00");
        assertThat(event.get("actorUserId").stringValue()).isEqualTo("system:aml-detection");
        assertThat(event.get("occurredAt").stringValue()).isEqualTo(START.plus(hours(10)).toString());
        assertThat(new String(alert.headers().lastHeader("eventId").value(), StandardCharsets.UTF_8))
                .isEqualTo(event.get("eventId").stringValue());
        assertThat(alert.value()).doesNotContain(TestMessages.PERSONAL_DATA);
        assertThat(alerts.isEmpty()).isTrue();
    }

    /** The incoming transfer arrives keyed by its sender: repartitioning brings it to the receiving account. */
    @Test
    void passThrough_followsMoneyIntoTheAccountAndOut() {
        UUID account = UUID.randomUUID();
        UUID incoming = transfer(UUID.randomUUID(), account, "40000.00", hours(0));
        UUID outgoing = transfer(account, UUID.randomUUID(), "38000.00", hours(3));

        JsonNode payload = JSON.readTree(alerts.readValue()).get("payload");

        assertThat(payload.get("ruleId").stringValue()).isEqualTo("R02");
        assertThat(payload.get("accountId").stringValue()).isEqualTo(account.toString());
        assertThat(ids(payload, "triggeringEventIds")).containsExactly(incoming, outgoing);
        assertThat(payload.get("thresholdAmount").get("amount").stringValue()).isEqualTo("36000.00");
        assertThat(alerts.isEmpty()).isTrue();
    }

    @Test
    void dormantAccount_isMeasuredFromItsLatestTransfer() {
        UUID account = UUID.randomUUID();
        transfer(account, UUID.randomUUID(), "100.00", hours(0));
        UUID large = transfer(account, UUID.randomUUID(), "60000.00", Duration.ofDays(120));

        JsonNode payload = JSON.readTree(alerts.readValue()).get("payload");

        assertThat(payload.get("ruleId").stringValue()).isEqualTo("R03");
        assertThat(ids(payload, "triggeringEventIds")).containsExactly(large);
        assertThat(payload.get("windowFrom").stringValue()).isEqualTo(START.toString());
    }

    @Test
    void newAccount_keepsItsOpeningAmongTheTriggeringEvents() {
        UUID account = UUID.randomUUID();
        UUID opening = UUID.randomUUID();
        opened.pipeInput(new TestRecord<>(account.toString(), TestMessages.accountOpened(opening, account, START),
                new RecordHeaders(), START));
        UUID large = transfer(account, UUID.randomUUID(), "60000.00", Duration.ofDays(2));

        JsonNode payload = JSON.readTree(alerts.readValue()).get("payload");

        assertThat(payload.get("ruleId").stringValue()).isEqualTo("R04");
        assertThat(ids(payload, "triggeringEventIds")).containsExactly(opening, large);
        assertThat(payload.get("transferIds")).hasSize(1);
        assertThat(payload.get("transferCount").intValue()).isOne();
    }

    /**
     * The race of the end-to-end test, made certain: transfer-service's event reaches detection before
     * account-service's opening of the account. The opening still raises the alert an opening in time raises, and
     * the metrics count the late opening and its alert.
     */
    @Test
    void newAccount_raisesItsAlert_whenTheOpeningArrivesAfterTheTransfer() {
        UUID account = UUID.randomUUID();
        UUID large = transfer(account, UUID.randomUUID(), "60000.00", Duration.ofDays(2));
        assertThat(alerts.isEmpty()).isTrue();
        UUID opening = UUID.randomUUID();

        opened.pipeInput(new TestRecord<>(account.toString(), TestMessages.accountOpened(opening, account, START),
                new RecordHeaders(), START));

        TestRecord<String, String> alert = alerts.readRecord();
        JsonNode payload = JSON.readTree(alert.value()).get("payload");
        assertThat(alert.key()).isEqualTo(account.toString());
        assertThat(contracts.validate(EventCatalog.AML_ALERT_RAISED_V1, alert.value())).isEmpty();
        assertThat(payload.get("ruleId").stringValue()).isEqualTo("R04");
        assertThat(ids(payload, "triggeringEventIds")).containsExactly(opening, large);
        assertThat(payload.get("windowFrom").stringValue()).isEqualTo(START.toString());
        assertThat(alerts.isEmpty()).isTrue();
        assertThat(meters.get(LateOpeningMetrics.REEVALUATIONS).counter().count()).isOne();
        assertThat(meters.get(LateOpeningMetrics.ALERTS).tag(LateOpeningMetrics.RULE_TAG, "R04").counter().count())
                .isOne();
    }

    /** Late or in time, the same events make the same alert: same alert id, same event id. */
    @Test
    void lateOpening_givesTheAlertOfAnOpeningInTime() {
        UUID account = UUID.randomUUID();
        UUID transferEvent = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        UUID openingEvent = UUID.randomUUID();
        String transfer = TestMessages.transfer(transferEvent, transferId, account, UUID.randomUUID(), "60000.00",
                START.plus(hours(1)));
        String opening = TestMessages.accountOpened(openingEvent, account, START);
        opened.pipeInput(new TestRecord<>(account.toString(), opening, new RecordHeaders(), START));
        posted.pipeInput(new TestRecord<>(account.toString(), transfer, new RecordHeaders(), START.plus(hours(1))));
        JsonNode inTime = JSON.readTree(alerts.readValue());
        stopTopology();
        startTopology();

        posted.pipeInput(new TestRecord<>(account.toString(), transfer, new RecordHeaders(), START.plus(hours(1))));
        opened.pipeInput(new TestRecord<>(account.toString(), opening, new RecordHeaders(), START));
        JsonNode late = JSON.readTree(alerts.readValue());

        assertThat(late.get("eventId")).isEqualTo(inTime.get("eventId"));
        assertThat(late.get("payload")).isEqualTo(inTime.get("payload"));
    }

    @Test
    void lateOpening_raisesNothing_forATransferAfterTheNewAccountPeriod() {
        UUID account = UUID.randomUUID();
        transfer(account, UUID.randomUUID(), "60000.00", Duration.ofDays(8));

        opened.pipeInput(new TestRecord<>(account.toString(),
                TestMessages.accountOpened(UUID.randomUUID(), account, START), new RecordHeaders(), START));

        assertThat(alerts.isEmpty()).isTrue();
        assertThat(meters.get(LateOpeningMetrics.REEVALUATIONS).counter().count()).isOne();
        assertThat(meters.get(LateOpeningMetrics.ALERTS).tag(LateOpeningMetrics.RULE_TAG, "R04").counter().count())
                .isZero();
    }

    @Test
    void ordinaryTraffic_raisesNothing() {
        UUID account = UUID.randomUUID();
        transfer(account, UUID.randomUUID(), "1200.00", hours(0));
        transfer(UUID.randomUUID(), account, "800.00", hours(1));
        transfer(account, UUID.randomUUID(), "46000.00", hours(2));

        assertThat(alerts.isEmpty()).isTrue();
    }

    /** The same events give the same alert and event ids on every run, so a replayed match is one alert. */
    @Test
    void alertAndEventIds_dependOnTheMatchOnly() {
        UUID account = UUID.randomUUID();
        UUID transferEvent = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        opened.pipeInput(new TestRecord<>(account.toString(),
                TestMessages.accountOpened(UUID.randomUUID(), account, START), new RecordHeaders(), START));
        String message = TestMessages.transfer(transferEvent, transferId, account, UUID.randomUUID(), "60000.00",
                START.plus(hours(1)));
        posted.pipeInput(new TestRecord<>(account.toString(), message, new RecordHeaders(), START.plus(hours(1))));
        JsonNode first = JSON.readTree(alerts.readValue());
        stopTopology();
        startTopology();

        opened.pipeInput(new TestRecord<>(account.toString(),
                TestMessages.accountOpened(UUID.randomUUID(), account, START), new RecordHeaders(), START));
        posted.pipeInput(new TestRecord<>(account.toString(), message, new RecordHeaders(), START.plus(hours(1))));
        JsonNode second = JSON.readTree(alerts.readValue());

        assertThat(second.get("eventId")).isEqualTo(first.get("eventId"));
        assertThat(second.get("payload").get("alertId")).isEqualTo(first.get("payload").get("alertId"));
    }

    private UUID transfer(UUID source, UUID target, String amount, Duration after) {
        UUID eventId = UUID.randomUUID();
        Instant occurredAt = START.plus(after);
        posted.pipeInput(new TestRecord<>(source.toString(),
                TestMessages.transfer(eventId, UUID.randomUUID(), source, target, amount, occurredAt),
                new RecordHeaders(), occurredAt));
        return eventId;
    }

    private static List<UUID> ids(JsonNode payload, String field) {
        return payload.get(field).valueStream().map(id -> UUID.fromString(id.stringValue())).toList();
    }

    private static Duration hours(long hours) {
        return Duration.ofHours(hours);
    }
}
