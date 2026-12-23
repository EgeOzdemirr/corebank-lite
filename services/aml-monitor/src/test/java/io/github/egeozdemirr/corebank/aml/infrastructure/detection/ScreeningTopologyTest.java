package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListInForce;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedEntries;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistScreening;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.ShippedLists;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import io.github.egeozdemirr.corebank.aml.support.TestWhitelist;
import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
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
 * belongs to, with the matched entry and no name; any other name is none. A match an approved whitelist entry covers
 * is an event of its own instead of an alert, and nothing else keeps an alert from being raised.
 */
class ScreeningTopologyTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant AT = Instant.parse("2026-11-02T08:00:00Z");
    private static final String LISTED = "Kerem Ali Yaptirimoglu";
    /** Listed by OFAC (entry 90005) and by the EU. */
    private static final String ON_TWO_LISTS = "Mehmet Hacı Dörtyolkapı";
    private static final String UNLISTED = "Elif Kumtepeli";

    @TempDir
    private Path stateDirectory;
    private final ContractSchemaValidator contracts = new ContractSchemaValidator();
    private TopologyTestDriver driver;
    private TestInputTopic<String, String> posted;
    private TestInputTopic<String, String> opened;
    private TestInputTopic<String, String> whitelist;
    private TestOutputTopic<String, String> alerts;
    private TestOutputTopic<String, String> suppressions;
    private final MeterRegistry meters = new SimpleMeterRegistry();

    @BeforeEach
    void startTopology() {
        StreamsBuilder builder = new StreamsBuilder();
        DetectionTopology front = new DetectionTopology(new EventEnvelopeReader(JSON),
                new DetectionProperties("banking.dlt.aml-monitor", Duration.ofDays(8)),
                DeadLetters.counter(new SimpleMeterRegistry()), DetectionStores.IN_MEMORY);
        ConfiguredNameMatching matching = new ConfiguredNameMatching();
        new ScreeningTopology(new PartyScreening(TestRules.sanctionsScreening(1),
                new SanctionsScreening(matching.normaliser(), matching.matcher(), ShippedLists.inForce())),
                new SanctionsWhitelist(new WhitelistScreening(new ListedEntries(ShippedLists.inForce())), JSON,
                        DetectionStores.IN_MEMORY, SuppressionMetrics.register(meters)),
                new AlertMessages(JSON)).screen(builder, front.monitoredEvents(builder));
        Properties settings = new Properties();
        settings.put(StreamsConfig.APPLICATION_ID_CONFIG, "corebank.aml-monitor.screening-test");
        settings.put(StreamsConfig.STATE_DIR_CONFIG, stateDirectory.toString());
        driver = new TopologyTestDriver(builder.build(), settings);
        posted = driver.createInputTopic(EventCatalog.TRANSFER_POSTED_V1.topic(), new StringSerializer(),
                new StringSerializer());
        opened = driver.createInputTopic(EventCatalog.ACCOUNT_OPENED_V1.topic(), new StringSerializer(),
                new StringSerializer());
        whitelist = driver.createInputTopic(EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1.topic(),
                new StringSerializer(), new StringSerializer());
        suppressions = driver.createOutputTopic(EventCatalog.AML_MATCH_SUPPRESSED_V1.topic(),
                new StringDeserializer(), new StringDeserializer());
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

    @Test
    void aMatchCoveredByAnApproval_isSuppressed_withTheEntryTheApproverAndTheListVersion() {
        WhitelistEntry approved = approvedFor(UUID.randomUUID());
        UUID eventId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        publish(approved);

        payTo(approved, eventId, transferId, AT.plusSeconds(60));

        assertThat(alerts.isEmpty()).isTrue();
        TestRecord<String, String> suppression = suppressions.readRecord();
        String account = approved.subject().match().account().toString();
        assertThat(suppression.key()).isEqualTo(account);
        assertThat(contracts.validate(EventCatalog.AML_MATCH_SUPPRESSED_V1, suppression.value())).isEmpty();
        assertThat(suppression.value()).doesNotContainIgnoringCase("Kerem").doesNotContainIgnoringCase("Yapt");
        JsonNode event = JSON.readTree(suppression.value());
        assertThat(new String(suppression.headers().lastHeader("eventId").value(), StandardCharsets.UTF_8))
                .isEqualTo(event.get("eventId").stringValue());
        JsonNode payload = event.get("payload");
        assertThat(payload.get("whitelistEntryId").stringValue()).isEqualTo(approved.id().toString());
        assertThat(payload.get("approvedBy").stringValue()).isEqualTo(TestWhitelist.SUPERVISOR.value());
        assertThat(payload.get("listVersionId").stringValue())
                .isEqualTo(approved.subject().listVersion().toString());
        assertThat(payload.get("groupingKey").stringValue()).isEqualTo(approved.subject().match().toString());
        assertThat(payload.get("triggeringEventIds").get(0).stringValue()).isEqualTo(eventId.toString());
        assertThat(payload.get("transferIds").get(0).stringValue()).isEqualTo(transferId.toString());
        assertThat(meters.get(SuppressionMetrics.SUPPRESSED).counter().count()).isOne();
    }

    @Test
    void aPartyOnTwoLists_isAnAlertPerEntry_onTheSameAccountAndEvent() {
        UUID account = UUID.randomUUID();

        payTo(account, ON_TWO_LISTS, AT);

        List<JsonNode> raised = payloads(alerts);
        assertThat(raised).extracting(payload -> payload.get("sanctionsMatch").get("groupingKey").stringValue())
                .containsExactlyInAnyOrder(account + "/OFAC_SDN/90005", account + "/EU_FSF/" + euEntry());
        assertThat(raised).extracting(payload -> payload.get("alertId").stringValue()).doesNotHaveDuplicates();
        assertThat(raised).extracting(payload -> payload.get("triggeringEventIds").toString()).hasSize(2)
                .containsOnly(raised.getFirst().get("triggeringEventIds").toString());
    }

    /** Before, only the first of the two was a match, and its approval silenced the second one too. */
    @Test
    void anApproval_suppressesItsOwnEntryOnly_andTheOtherEntryTheNameMatchesIsStillAnAlert() {
        UUID account = UUID.randomUUID();
        ListInForce ofac = ShippedLists.inForce().getFirst();
        SanctionsListEntry whitelisted = ofac.list().entries().stream()
                .filter(entry -> entry.entryId().value().equals("90005")).findFirst().orElseThrow();
        publish(TestWhitelist.proposed(new WhitelistSubject(new MatchGroupingKey(new AccountId(account),
                SanctionsSource.OFAC_SDN, whitelisted.entryId()), new AlertId(UUID.randomUUID()),
                ofac.version().versionId(), ListEntryDigest.of(whitelisted)))
                .approve(TestWhitelist.bySupervisor(AT)));

        payTo(account, ON_TWO_LISTS, AT.plusSeconds(60));

        assertThat(payloads(suppressions)).singleElement()
                .satisfies(payload -> assertThat(payload.get("listEntryId").stringValue()).isEqualTo("90005"));
        assertThat(payloads(alerts)).singleElement().satisfies(payload -> assertThat(
                payload.get("sanctionsMatch").get("groupingKey").stringValue())
                .isEqualTo(account + "/EU_FSF/" + euEntry()));
    }

    /** Judged by when the payment occurred, not by when it is read. */
    @Test
    void aPaymentBeforeTheApprovalOrAfterItsEnd_isAnAlert() {
        WhitelistEntry approved = approvedFor(UUID.randomUUID());
        publish(approved);

        pay(approved, AT.minusSeconds(1));
        pay(approved, AT);
        pay(approved, approved.endsAt().orElseThrow());

        assertThat(alerts.getQueueSize()).isEqualTo(2);
        assertThat(suppressions.getQueueSize()).isOne();
    }

    @Test
    void aRevokedEntry_coversOnlyWhatOccurredBeforeItsRevocation() {
        WhitelistEntry approved = approvedFor(UUID.randomUUID());
        publish(approved);
        publish(approved.revoke(TestWhitelist.bySupervisor(AT.plusSeconds(3600))));

        pay(approved, AT.plusSeconds(60));
        pay(approved, AT.plusSeconds(3600));

        assertThat(suppressions.getQueueSize()).isOne();
        assertThat(alerts.getQueueSize()).isOne();
    }

    /** The decision was about another description of the listed entry than the one the list in force gives. */
    @Test
    void anApprovalOfAChangedListedEntry_coversNothing() {
        WhitelistSubject outdated = TestWhitelist.subject(new AccountId(UUID.randomUUID()),
                new ListEntryDigest("0".repeat(64)));
        WhitelistEntry approved = TestWhitelist.proposed(outdated).approve(TestWhitelist.bySupervisor(AT));
        publish(approved);

        pay(approved, AT.plusSeconds(60));

        assertThat(alerts.getQueueSize()).isOne();
        assertThat(suppressions.isEmpty()).isTrue();
    }

    @Test
    void aProposal_aRejection_anUnreadableStateAndAnotherAccountsApproval_coverNothing() {
        WhitelistEntry proposed = TestWhitelist.proposed();
        WhitelistEntry rejected = TestWhitelist.proposed().reject(TestWhitelist.bySupervisor(AT));
        WhitelistEntry unreadable = approvedFor(UUID.randomUUID());
        publish(proposed);
        publish(rejected);
        whitelist.pipeInput(unreadable.subject().match().toString(), "{\"eventType\":\"AmlWhitelistEntryChanged\"}");
        publish(approvedFor(UUID.randomUUID()));

        pay(proposed, AT.plusSeconds(60));
        pay(rejected, AT.plusSeconds(60));
        pay(unreadable, AT.plusSeconds(60));

        assertThat(alerts.getQueueSize()).isEqualTo(3);
        assertThat(suppressions.isEmpty()).isTrue();
        assertThat(meters.get(SuppressionMetrics.SUPPRESSED).counter().count()).isZero();
    }

    /** Approved at AT, for the shipped entry that is named {@link #LISTED}. */
    private static WhitelistEntry approvedFor(UUID account) {
        return TestWhitelist.proposed(TestWhitelist.subject(new AccountId(account),
                ListEntryDigest.of(TestWhitelist.listedEntry()))).approve(TestWhitelist.bySupervisor(AT));
    }

    private void publish(WhitelistEntry entry) {
        String state = TestWhitelist.changedEvent(entry);
        assertThat(contracts.validate(EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1, state)).isEmpty();
        whitelist.pipeInput(entry.subject().match().toString(), state);
    }

    private void pay(WhitelistEntry entry, Instant at) {
        payTo(entry, UUID.randomUUID(), UUID.randomUUID(), at);
    }

    private void payTo(UUID account, String beneficiary, Instant at) {
        UUID source = UUID.randomUUID();
        posted.pipeInput(new TestRecord<>(source.toString(), TestMessages.withPayloadField(TestMessages.transfer(
                UUID.randomUUID(), UUID.randomUUID(), source, account, "12000.00", at), "beneficiaryName",
                beneficiary), at));
    }

    private static List<JsonNode> payloads(TestOutputTopic<String, String> topic) {
        return topic.readValuesToList().stream().map(event -> JSON.readTree(event).get("payload")).toList();
    }

    /** The EU list's entry for {@link #ON_TWO_LISTS}. */
    private static String euEntry() {
        return ShippedLists.inForce().getLast().list().entries().stream()
                .filter(entry -> entry.primaryName().value().equals(ON_TWO_LISTS)).findFirst().orElseThrow()
                .entryId().value();
    }

    private void payTo(WhitelistEntry entry, UUID eventId, UUID transferId, Instant at) {
        UUID source = UUID.randomUUID();
        posted.pipeInput(new TestRecord<>(source.toString(), TestMessages.withPayloadField(TestMessages.transfer(
                eventId, transferId, source, entry.subject().match().account().value(), "12000.00", at),
                "beneficiaryName", LISTED), at));
    }
}
