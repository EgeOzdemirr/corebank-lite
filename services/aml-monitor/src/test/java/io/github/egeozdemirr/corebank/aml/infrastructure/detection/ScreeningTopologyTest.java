package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsScreening;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.ShippedLists;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Properties;
import java.util.UUID;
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

/**
 * R05 on the topology, against the shipped synthetic lists (ADR-0031): a listed name is an alert on the account it
 * belongs to, with the matched entry and no name; any other name is none.
 */
class ScreeningTopologyTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant AT = Instant.parse("2026-11-02T08:00:00Z");
    private static final String LISTED = "Kerem Ali Yaptirimoglu";
    private static final String UNLISTED = "Elif Kumtepeli";

    @TempDir
    private Path stateDirectory;
    private final ContractSchemaValidator contracts = new ContractSchemaValidator();
    private TopologyTestDriver driver;
    private TestInputTopic<String, String> posted;
    private TestInputTopic<String, String> opened;
    private TestOutputTopic<String, String> alerts;

    @BeforeEach
    void startTopology() {
        StreamsBuilder builder = new StreamsBuilder();
        DetectionTopology front = new DetectionTopology(new EventEnvelopeReader(JSON),
                new DetectionProperties("banking.dlt.aml-monitor", Duration.ofDays(8)),
                DeadLetters.counter(new SimpleMeterRegistry()), DetectionStores.IN_MEMORY);
        ConfiguredNameMatching matching = new ConfiguredNameMatching();
        new ScreeningTopology(new PartyScreening(TestRules.sanctionsScreening(1),
                new SanctionsScreening(matching.normaliser(), matching.matcher(), ShippedLists.inForce())),
                new AlertMessages(JSON)).screen(front.monitoredEvents(builder));
        Properties settings = new Properties();
        settings.put(StreamsConfig.APPLICATION_ID_CONFIG, "corebank.aml-monitor.screening-test");
        settings.put(StreamsConfig.STATE_DIR_CONFIG, stateDirectory.toString());
        driver = new TopologyTestDriver(builder.build(), settings);
        posted = driver.createInputTopic(EventCatalog.TRANSFER_POSTED_V1.topic(), new StringSerializer(),
                new StringSerializer());
        opened = driver.createInputTopic(EventCatalog.ACCOUNT_OPENED_V1.topic(), new StringSerializer(),
                new StringSerializer());
        alerts = driver.createOutputTopic(EventCatalog.AML_ALERT_RAISED_V1.topic(), new StringDeserializer(),
                new StringDeserializer());
    }

    @AfterEach
    void stopTopology() {
        driver.close();
    }

    @Test
    void aListedBeneficiary_isAnAlertOnTheTargetAccount_thatFollowsTheContract_andHoldsNoName() {
        UUID eventId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        String transfer = TestMessages.withPayloadField(TestMessages.transfer(eventId, transferId, source, target,
                "12000.00", AT), "beneficiaryName", LISTED);
        posted.pipeInput(new TestRecord<>(source.toString(), transfer, AT));

        TestRecord<String, String> alert = alerts.readRecord();
        assertThat(alert.key()).isEqualTo(target.toString());
        assertThat(contracts.validate(EventCatalog.AML_ALERT_RAISED_V1, alert.value())).isEmpty();
        assertThat(alert.value()).doesNotContainIgnoringCase("Kerem").doesNotContainIgnoringCase("Yapt");
        JsonNode payload = JSON.readTree(alert.value()).get("payload");
        assertThat(payload.get("ruleId").stringValue()).isEqualTo("R05");
        assertThat(payload.get("accountId").stringValue()).isEqualTo(target.toString());
        assertThat(payload.get("transferIds").get(0).stringValue()).isEqualTo(transferId.toString());
        assertThat(payload.get("triggeringEventIds").get(0).stringValue()).isEqualTo(eventId.toString());
        assertThat(payload.get("totalAmount").get("amount").stringValue()).isEqualTo("12000.00");
        assertThat(payload.get("thresholdAmount").get("amount").stringValue()).isEqualTo("0.00");
        JsonNode match = payload.get("sanctionsMatch");
        assertThat(match.get("groupingKey").stringValue()).isEqualTo(target + "/OFAC_SDN/"
                + match.get("listEntryId").stringValue());
        assertThat(match.get("listVersionId").stringValue())
                .isEqualTo(ShippedLists.inForce().getFirst().version().versionId().toString());
        assertThat(match.get("similarity").stringValue()).isGreaterThanOrEqualTo("0.8500");
        assertThat(alerts.isEmpty()).isTrue();
    }

    @Test
    void aListedHolder_isAnAlertOnTheAccountOpened() {
        UUID account = UUID.randomUUID();
        String opening = TestMessages.withPayloadField(TestMessages.accountOpened(UUID.randomUUID(), account, AT),
                "holderName", LISTED);
        opened.pipeInput(new TestRecord<>(account.toString(), opening, AT));

        TestRecord<String, String> alert = alerts.readRecord();
        assertThat(alert.key()).isEqualTo(account.toString());
        assertThat(contracts.validate(EventCatalog.AML_ALERT_RAISED_V1, alert.value())).isEmpty();
        assertThat(JSON.readTree(alert.value()).get("payload").get("transferCount").intValue()).isZero();
    }

    @Test
    void anUnlistedName_raisesNothing() {
        UUID source = UUID.randomUUID();
        posted.pipeInput(new TestRecord<>(source.toString(), TestMessages.withPayloadField(TestMessages.transfer(
                UUID.randomUUID(), UUID.randomUUID(), source, UUID.randomUUID(), "12000.00", AT),
                "beneficiaryName", UNLISTED), AT));

        assertThat(alerts.isEmpty()).isTrue();
    }
}
