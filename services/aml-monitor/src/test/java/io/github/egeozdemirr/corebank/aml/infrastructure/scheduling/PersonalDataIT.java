package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.aml.application.HoldPartiesService;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.Iban;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.TestKeys;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.aml.support.TopicClient;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.KeyedHash;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.support.KafkaHeaders;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Personal data in aml-monitor against a real database and broker (ADR-0030): every posted transfer's parties are
 * held encrypted, the hold job keeps those of alerted transfers and releases the rest after the hold, alerted
 * transfers whose parties are gone are marked, and kept parties are erased in place once due. The database refuses
 * every other change to kept parties.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class PersonalDataIT {

    private static final Duration FALSE_POSITIVES_KEPT = Duration.ofDays(90);
    private static final Duration TRUE_POSITIVES_KEPT = Duration.ofDays(2922);
    private static final Duration HELD = Duration.ofSeconds(60);
    private static final Duration LONGER_THAN_THE_HOLD = Duration.ofDays(5);
    private static final String TRANSFERS = EventCatalog.TRANSFER_POSTED_V1.topic();

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private HoldPartiesService holdParties;

    @Autowired
    private PartyHoldJob holdJob;

    @Autowired
    private RetentionJob retentionJob;

    @Autowired
    private FieldCipher cipher;

    @Autowired
    private KeyedHash ibanIndex;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private RuleSet rulesInForce;

    private TopicClient topics;

    @BeforeEach
    void connect() {
        topics = new TopicClient(kafka.getBootstrapServers());
    }

    @Test
    void aPostedTransfersPartiesAreHeldEncrypted_andTheirIbansOnlyAsKeyedHashes() {
        UUID transferId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();

        topics.publish(TRANSFERS, UUID.randomUUID().toString(), TestMessages.transfer(eventId, transferId,
                UUID.randomUUID(), UUID.randomUUID(), "1000.00", TestMessages.OCCURRED_AT), eventId);

        await().atMost(HELD).until(() -> held(transferId));
        Map<String, Object> row = jdbc.sql("SELECT * FROM held_transfer_party WHERE transfer_id = ?")
                .param(transferId).query().singleRow();
        assertThat(row.values()).allSatisfy(value -> assertThat(containsPersonalData(value)).isFalse());
        assertThat((byte[]) row.get("source_iban_hash")).isEqualTo(ibanIndex.of(TestMessages.SOURCE_IBAN));
        assertThat(cipher.decrypt((byte[]) row.get("beneficiary_name"), ProtectedColumn.HELD_BENEFICIARY_NAME,
                transferId)).isEqualTo(TestMessages.BENEFICIARY_NAME);
        assertThat(((Timestamp) row.get("occurred_at")).toInstant()).isEqualTo(TestMessages.OCCURRED_AT);
    }

    @Test
    void aTransferEventWithoutAValidIban_reachesTheDeadLetterTopicFromTheHold() {
        UUID transferId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String message = TestMessages.withPayloadField(TestMessages.transfer(eventId, transferId, UUID.randomUUID(),
                UUID.randomUUID(), "1000.00", TestMessages.OCCURRED_AT), "sourceIban", "not an IBAN");

        topics.publish(TRANSFERS, transferId.toString(), message, eventId);

        topics.readUntil(KafkaContainerConfiguration.DEAD_LETTER_TOPIC, received -> received.stream()
                .anyMatch(record -> isFromTheHold(record.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_CONSUMER_GROUP))
                        && transferId.toString().equals(TopicClient.text(record.key()))));
        assertThat(held(transferId)).isFalse();
    }

    @Test
    void theHoldJob_keepsTheAlertedTransfersParties_andReleasesEveryHeldRowAfterTheHold() {
        TransferParties alerted = parties();
        TransferParties notAlerted = parties();
        hold(alerted);
        hold(notAlerted);
        insertAlert(Instant.now(), alerted.transferId());

        holdJob.run();

        assertThat(state(alerted.transferId())).isEqualTo("KEPT");
        assertThat(cipher.decrypt(alertParty(alerted.transferId(), "beneficiary_name"),
                ProtectedColumn.ALERT_BENEFICIARY_NAME, alerted.transferId().value()))
                .isEqualTo(alerted.beneficiaryName().value());
        assertThat(alertParty(alerted.transferId(), "target_iban_hash"))
                .isEqualTo(ibanIndex.of(alerted.targetIban().value()));
        assertThat(alertPartyExists(notAlerted.transferId())).isFalse();
        assertThat(held(alerted.transferId())).isTrue();

        age(alerted.transferId(), notAlerted.transferId());
        assertThat(overdue()).isPositive();
        holdJob.run();

        assertThat(held(alerted.transferId())).isFalse();
        assertThat(held(notAlerted.transferId())).isFalse();
        assertThat(state(alerted.transferId())).isEqualTo("KEPT");
        assertThat(overdue()).isZero();
        assertThat(counter(PersonalDataMetrics.RELEASED)).isGreaterThanOrEqualTo(2);
    }

    @Test
    void partiesGoneBeforeTheirAlert_areMarkedUnavailable_andKeptIfTheyArriveAfterAll() {
        TransferParties late = parties();
        insertAlert(Instant.now().minus(LONGER_THAN_THE_HOLD), late.transferId());
        long unavailableBefore = counter(PersonalDataMetrics.UNAVAILABLE);

        holdJob.run();

        assertThat(state(late.transferId())).isEqualTo("UNAVAILABLE");
        assertThat(counter(PersonalDataMetrics.UNAVAILABLE)).isGreaterThan(unavailableBefore);

        hold(late);
        holdJob.run();

        assertThat(state(late.transferId())).isEqualTo("KEPT");
    }

    @Test
    void retention_erasesDuePartiesInPlace_andCountsRowsByKey() {
        TransferParties due = parties();
        hold(due);
        UUID alert = insertAlert(Instant.now(), due.transferId());
        holdJob.run();
        retentionJob.run();
        assertThat(eraseAfter(due.transferId())).as("an open alert keeps its parties").isNull();
        dismiss(alert, Instant.now().minus(FALSE_POSITIVES_KEPT).minusSeconds(1), false);

        retentionJob.run();

        Map<String, Object> row = jdbc.sql("SELECT * FROM aml_alert_party WHERE transfer_id = ?")
                .param(due.transferId().value()).query().singleRow();
        assertThat(row.get("state")).isEqualTo("ERASED");
        assertThat(row.get("erased_at")).isNotNull();
        assertThat(Arrays.asList(row.get("source_iban_hash"), row.get("target_iban_hash"), row.get("source_iban"),
                row.get("target_iban"), row.get("beneficiary_name"))).containsOnlyNulls();
        assertThat(counter(PersonalDataMetrics.ERASED)).isGreaterThanOrEqualTo(1);
        assertThat(meters.find(PersonalDataMetrics.ROWS_BY_KEY)
                .tag(PersonalDataMetrics.KEY_TAG, TestKeys.FIELD_KEY_ID).gauge()).isNotNull();
    }

    /** The latest decision counts, whichever case or dismissal it was. */
    @Test
    void partiesAreKept_asLongAsTheLastDecisionOnTheirTransferSays() {
        TransferParties shared = parties();
        hold(shared);
        UUID first = insertAlert(Instant.now(), shared.transferId());
        UUID second = insertAlert(Instant.now(), shared.transferId());
        holdJob.run();
        Instant dismissedAt = Instant.now().minus(FALSE_POSITIVES_KEPT).minusSeconds(1).truncatedTo(ChronoUnit.MICROS);
        dismiss(first, dismissedAt, false);
        retentionJob.run();
        assertThat(eraseAfter(shared.transferId())).as("the second alert is open").isNull();

        Instant closedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        closeCase(second, "TRUE_POSITIVE_NO_REPORT", closedAt);
        retentionJob.run();

        assertThat(eraseAfter(shared.transferId())).isEqualTo(closedAt.plus(TRUE_POSITIVES_KEPT));
        assertThat(state(shared.transferId())).isEqualTo("KEPT");
    }

    @Test
    void anUndecidedAlert_keepsPartiesThatWereDue() {
        TransferParties due = parties();
        hold(due);
        Instant longAgo = Instant.now().minus(FALSE_POSITIVES_KEPT).minusSeconds(1);
        dismiss(insertAlert(Instant.now(), due.transferId()), longAgo, false);
        UUID sampled = insertAlert(Instant.now(), due.transferId());
        holdJob.run();
        dismiss(sampled, longAgo, true);
        setEraseAfter(due.transferId(), Instant.now().minusSeconds(1));

        retentionJob.run();
        assertThat(state(due.transferId())).as("the sampled dismissal is not reviewed yet").isEqualTo("KEPT");

        jdbc.sql("UPDATE aml_alert_dismissal SET verdict = 'UPHELD', reviewed_by = 'supervisor', reviewed_at = ? "
                + "WHERE alert_id = ?").params(Timestamp.from(longAgo), sampled).update();
        retentionJob.run();
        assertThat(state(due.transferId())).isEqualTo("ERASED");
    }

    @Test
    void theDatabaseRefusesEveryOtherChangeToKeptParties() {
        TransferParties kept = parties();
        hold(kept);
        insertAlert(Instant.now(), kept.transferId());
        holdJob.run();
        UUID transfer = kept.transferId().value();
        setEraseAfter(kept.transferId(), Instant.now().plus(Duration.ofDays(90)));

        List<String> refused = List.of(
                "DELETE FROM aml_alert_party WHERE transfer_id = ?",
                "UPDATE aml_alert_party SET beneficiary_name = source_iban WHERE transfer_id = ?",
                "UPDATE aml_alert_party SET state = 'UNAVAILABLE', source_iban_hash = NULL, target_iban_hash = NULL,"
                        + " source_iban = NULL, target_iban = NULL, beneficiary_name = NULL WHERE transfer_id = ?",
                "UPDATE aml_alert_party SET state = 'ERASED', erased_at = now() WHERE transfer_id = ?",
                "UPDATE aml_alert_party SET source_iban = NULL WHERE transfer_id = ?",
                "UPDATE aml_alert_party SET erase_after = erase_after - interval '1 day' WHERE transfer_id = ?",
                "UPDATE aml_alert_party SET erase_after = NULL WHERE transfer_id = ?");
        for (String statement : refused) {
            assertThatThrownBy(() -> jdbc.sql(statement).param(transfer).update())
                    .as(statement).isInstanceOf(DataAccessException.class);
        }
        assertThatThrownBy(() -> jdbc.sql("TRUNCATE aml_alert_party").update())
                .isInstanceOf(DataAccessException.class);
        assertThat(state(kept.transferId())).isEqualTo("KEPT");
    }

    private static TransferParties parties() {
        return new TransferParties(new TransferId(UUID.randomUUID()), TestMessages.OCCURRED_AT,
                new Iban(TestMessages.SOURCE_IBAN), new Iban(TestMessages.TARGET_IBAN),
                new PartyName(TestMessages.BENEFICIARY_NAME));
    }

    private void hold(TransferParties parties) {
        holdParties.hold(new EventId(UUID.randomUUID()), parties);
    }

    /** Alerts are append-only, so one recorded in the past is inserted as such rather than stored and aged. */
    private UUID insertAlert(Instant recordedAt, TransferId transfer) {
        RuleDefinition rule = rulesInForce.definitions().getFirst();
        UUID alertId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO aml_alert (alert_id, raised_by_event_id, rule_id, rule_version, parameter_digest,
                                       account_id, window_from, window_until, transfer_count, total_amount,
                                       threshold_amount, currency, score, detected_at, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, 60000.00, 35000.00, 'TRY', 1, ?, ?)""")
                .params(alertId, UUID.randomUUID(), rule.ruleId().value(), rule.version().number(),
                        rule.digest().hex(), UUID.randomUUID(), Timestamp.from(TestMessages.OCCURRED_AT),
                        Timestamp.from(TestMessages.OCCURRED_AT), Timestamp.from(TestMessages.OCCURRED_AT),
                        Timestamp.from(recordedAt))
                .update();
        jdbc.sql("INSERT INTO aml_alert_trigger (alert_id, position, event_id) VALUES (?, 0, ?)")
                .params(alertId, UUID.randomUUID()).update();
        jdbc.sql("INSERT INTO aml_alert_transfer (alert_id, position, transfer_id) VALUES (?, 0, ?)")
                .params(alertId, transfer.value()).update();
        return alertId;
    }

    private void dismiss(UUID alert, Instant at, boolean sampled) {
        jdbc.sql("INSERT INTO aml_alert_dismissal (alert_id, reason_code, note, dismissed_by, dismissed_at, sampled) "
                        + "VALUES (?, 'EXPECTED_ACTIVITY', ?, 'analyst', ?, ?)")
                .params(alert, cipher.encrypt("A note", ProtectedColumn.DISMISSAL_NOTE, alert), Timestamp.from(at),
                        sampled).update();
    }

    /** Through the states the database allows. */
    private void closeCase(UUID alert, String outcome, Instant at) {
        UUID caseId = UUID.randomUUID();
        UUID step = UUID.randomUUID();
        jdbc.sql("INSERT INTO aml_case (case_id, account_id, status, version, opened_by, opened_at) "
                + "SELECT ?, account_id, 'OPEN', 1, 'analyst', now() FROM aml_alert WHERE alert_id = ?")
                .params(caseId, alert).update();
        jdbc.sql("INSERT INTO aml_case_step (step_id, case_id, number, action, actor, occurred_at) "
                + "VALUES (?, ?, 1, 'OPENED', 'analyst', now())").params(step, caseId).update();
        jdbc.sql("INSERT INTO aml_case_alert (alert_id, case_id, step_id) VALUES (?, ?, ?)")
                .params(alert, caseId, step).update();
        jdbc.sql("UPDATE aml_case SET status = 'UNDER_REVIEW', version = 2, assigned_to = 'analyst' WHERE case_id = ?")
                .param(caseId).update();
        jdbc.sql("UPDATE aml_case SET status = 'PENDING_CLOSURE', version = 3, proposed_outcome = ?, "
                + "proposed_reason = 'PURPOSE_DOCUMENTED', proposed_by = 'analyst', proposed_at = now() "
                + "WHERE case_id = ?").params(outcome, caseId).update();
        jdbc.sql("UPDATE aml_case SET status = 'CLOSED', version = 4, closed_by = 'supervisor', closed_at = ? "
                + "WHERE case_id = ?").params(Timestamp.from(at), caseId).update();
    }

    private @Nullable Instant eraseAfter(TransferId transfer) {
        return jdbc.sql("SELECT erase_after FROM aml_alert_party WHERE transfer_id = ?").param(transfer.value())
                .query((row, number) -> Optional.ofNullable(row.getTimestamp(1)).map(Timestamp::toInstant)).single()
                .orElse(null);
    }

    private void age(TransferId... transfers) {
        for (TransferId transfer : transfers) {
            jdbc.sql("UPDATE held_transfer_party SET recorded_at = recorded_at - ? * interval '1 second'"
                            + " WHERE transfer_id = ?")
                    .params(LONGER_THAN_THE_HOLD.toSeconds(), transfer.value()).update();
        }
    }

    private void setEraseAfter(TransferId transfer, Instant eraseAfter) {
        jdbc.sql("UPDATE aml_alert_party SET erase_after = ? WHERE transfer_id = ?")
                .params(Timestamp.from(eraseAfter), transfer.value()).update();
    }

    private boolean held(UUID transferId) {
        return jdbc.sql("SELECT count(*) FROM held_transfer_party WHERE transfer_id = ?").param(transferId)
                .query(Long.class).single() == 1;
    }

    private boolean held(TransferId transfer) {
        return held(transfer.value());
    }

    private boolean alertPartyExists(TransferId transfer) {
        return jdbc.sql("SELECT count(*) FROM aml_alert_party WHERE transfer_id = ?").param(transfer.value())
                .query(Long.class).single() == 1;
    }

    private String state(TransferId transfer) {
        return jdbc.sql("SELECT state FROM aml_alert_party WHERE transfer_id = ?").param(transfer.value())
                .query(String.class).single();
    }

    private byte[] alertParty(TransferId transfer, String column) {
        return jdbc.sql("SELECT " + column + " FROM aml_alert_party WHERE transfer_id = ?").param(transfer.value())
                .query(byte[].class).single();
    }

    private long overdue() {
        return (long) meters.get(PersonalDataMetrics.OVERDUE).gauge().value();
    }

    private long counter(String name) {
        return (long) meters.get(name).counter().count();
    }

    private static boolean isFromTheHold(org.apache.kafka.common.header.Header group) {
        return group != null && "corebank.aml-monitor.party-hold".equals(TopicClient.text(group.value()));
    }

    private static boolean containsPersonalData(Object value) {
        String text = value instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8)
                : String.valueOf(value);
        return TestMessages.PERSONAL_DATA.stream().anyMatch(text::contains);
    }
}
