package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOTE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.PARTIES;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.TEXT;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.application.DecideClosureService;
import io.github.egeozdemirr.corebank.aml.application.DismissAlertService;
import io.github.egeozdemirr.corebank.aml.application.EvidenceKeys;
import io.github.egeozdemirr.corebank.aml.application.HoldPartiesService;
import io.github.egeozdemirr.corebank.aml.application.ReadEvidencePackService;
import io.github.egeozdemirr.corebank.aml.application.RevealEvidenceKeyService;
import io.github.egeozdemirr.corebank.aml.application.StoreAlertService;
import io.github.egeozdemirr.corebank.aml.application.WorkCaseService;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.DismissalReason;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.StructuringParameters;
import io.github.egeozdemirr.corebank.aml.domain.staff.DataReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.RecordedViews;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import io.github.egeozdemirr.corebank.aml.support.TopicClient;
import io.github.egeozdemirr.corebank.aml.support.VerificationScript;
import io.github.egeozdemirr.corebank.aml.support.VerificationScript.Result;
import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.kafka.KafkaContainer;

/**
 * What is left of a decided alert when its retention periods end, against a real database and broker (ADR-0034): the
 * key goes, on record and never early, and the pack stays provable; after 8 years the whole record goes, on record too.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class CaseRetentionIT {

    private static final Viewer VIEWER = RecordedViews.investigating(SUPERVISOR);
    private static final Duration FALSE_POSITIVE_KEPT = Duration.ofDays(90);
    private static final Duration OTHERS_KEPT = Duration.ofDays(2922);
    private static final Duration MOMENT = Duration.ofMinutes(5);
    private static final String NAME_CASE = "INSERT INTO aml_record_deletion (kind, record_id, decided_at, deleted_at) "
            + "SELECT 'CASE', case_id, closed_at, now() FROM aml_case WHERE case_id = ?";
    private static final DataReader OVERSEER = new DataReader(SUPERVISOR, true);
    private static final DataReader AUDITOR = DataReader.auditor(new StaffId("auditor-1"));

    @Autowired
    private KafkaContainer kafka;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private RuleSet rulesInForce;
    @Autowired
    private StoreAlertService alertStore;
    @Autowired
    private HoldPartiesService holdParties;
    @Autowired
    private WorkCaseService work;
    @Autowired
    private DecideClosureService closures;
    @Autowired
    private ReadEvidencePackService evidence;
    @Autowired
    private EvidenceKeys keys;
    @Autowired
    private RevealEvidenceKeyService reveals;
    @Autowired
    private DismissAlertService dismissals;
    @Autowired
    private PartyHoldJob holdJob;
    @Autowired
    private RetentionJob partyRetention;
    @Autowired
    private CaseRetentionJob job;
    @Autowired
    private Clock clock;

    @TempDir
    private Path directory;

    private final ContractSchemaValidator contracts = new ContractSchemaValidator();
    private final AccountId account = account();

    /** The same bytes before and after: what changes is that nobody can read the parties in them any more. */
    @Test
    void aFalsePositivesPartiesKey_isDestroyedAfter90Days_whileItsNotesAndTheProofStay() {
        CaseId id = closedCase(ClosureOutcome.FALSE_POSITIVE, ClosureReason.DATA_ERROR);
        EvidencePack pack = evidence.packOf(id, VIEWER);
        VerificationScript script = new VerificationScript(directory);
        String file = script.save(pack.content()).toString();
        String digest = pack.manifestDigest().hex();
        String partiesKey = reveals.reveal(id, EvidencePart.PARTIES, RevealReason.DECISION_REVIEW, OVERSEER).hex();
        String notesKey = reveals.reveal(id, EvidencePart.NOTES, RevealReason.AUDIT_SAMPLING, AUDITOR).hex();
        Result parties = script.run(Map.of(VerificationScript.KEY, partiesKey), VerificationScript.OPEN, "parties",
                file, digest);
        assertThat(parties.exitCode()).as(parties.output()).isEqualTo(VerificationScript.VERIFIED);
        assertThat(parties.output()).as("the parties were still in the hold")
                .contains(PARTIES.beneficiaryName().value()).doesNotContain(TEXT);

        closedAgo(id, FALSE_POSITIVE_KEPT.minus(MOMENT));
        job.run();
        assertThat(keys.keyOf(id, EvidencePart.PARTIES)).as("a moment too early").isPresent();
        assertRefused("DELETE FROM aml_evidence_key WHERE case_id = ?", id);

        closedAgo(id, FALSE_POSITIVE_KEPT.plus(MOMENT));
        job.run();

        assertThat(keys.keyOf(id, EvidencePart.PARTIES)).isEmpty();
        assertThatThrownBy(() -> reveals.reveal(id, EvidencePart.PARTIES, RevealReason.DECISION_REVIEW, OVERSEER))
                .isInstanceOf(CaseRefusedException.class).hasMessageContaining("not kept");
        assertThat(reveals.reveal(id, EvidencePart.NOTES, RevealReason.AUDIT_SAMPLING, AUDITOR).hex())
                .isEqualTo(notesKey);
        assertRefused("DELETE FROM aml_evidence_notes_key WHERE case_id = ?", id);
        assertThat(evidence.packOf(id, VIEWER).content()).isEqualTo(pack.content());
        Result notes = script.run(Map.of(VerificationScript.KEY, notesKey), VerificationScript.OPEN, "notes",
                script.save(evidence.packOf(id, VIEWER).content()).toString(), digest);
        assertThat(notes.exitCode()).as(notes.output()).isEqualTo(VerificationScript.VERIFIED);
        assertThat(notes.output()).contains(TEXT).doesNotContain(PARTIES.beneficiaryName().value());

        assertThat(published(EventCatalog.AML_EVIDENCE_KEY_REVEALED_V1, 3)).allSatisfy(event ->
                assertThat(event).contains(id.toString()).doesNotContain(partiesKey, notesKey))
                .anySatisfy(event -> assertThat(event).contains("\"PARTIES\"", SUPERVISOR.value()))
                .anySatisfy(event -> assertThat(event).contains("\"NOTES\"", AUDITOR.staff().value()));
        assertThat(published(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1, 1)).singleElement().asString()
                .contains(id.toString(), "system:aml-case-retention", "\"PARTIES\"", "FALSE_POSITIVE")
                .doesNotContain(partiesKey);
    }

    /** Both parts of any other case, and the notes of every case: the pack says why as long as the case record does. */
    @Test
    void everyOtherKey_isKeptFor8Years() {
        CaseId id = closedCase(ClosureOutcome.TRUE_POSITIVE_NO_REPORT, ClosureReason.PURPOSE_DOCUMENTED);
        closedAgo(id, OTHERS_KEPT.minus(MOMENT));

        job.run();
        for (EvidencePart part : EvidencePart.values()) {
            assertThat(keys.keyOf(id, part)).as("%s", part).isPresent();
        }
        for (String table : List.of("aml_evidence_key", "aml_evidence_notes_key")) {
            assertRefused("DELETE FROM " + table + " WHERE case_id = ?", id);
            assertRefused("UPDATE " + table + " SET encrypted_key = '\\x01' WHERE case_id = ?", id);
        }

        closedAgo(id, OTHERS_KEPT.plus(MOMENT));
        job.run();
        assertThat(keys.keyOf(id, EvidencePart.NOTES)).isEmpty();
        assertThat(keys.keyOf(id, EvidencePart.PARTIES)).isEmpty();
        assertThat(published(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1, 2)).hasSize(2)
                .anySatisfy(event -> assertThat(event).contains("\"NOTES\""))
                .anySatisfy(event -> assertThat(event).contains("\"PARTIES\""));
    }

    @Test
    void aClosedCase_isDeletedAfter8Years_withEverythingInIt() {
        AlertId alert = alert();
        CaseId id = closedCase(alert, ClosureOutcome.TRUE_POSITIVE_NO_REPORT, ClosureReason.PURPOSE_DOCUMENTED);
        VerificationScript script = new VerificationScript(directory);
        EvidencePack pack = evidence.packOf(id, VIEWER);
        String copy = script.save(pack.content()).toString();

        closedAgo(id, OTHERS_KEPT.minus(MOMENT));
        job.run();
        assertThat(rowsOf(id, alert)).as("a moment too early").isGreaterThan(0);
        assertRefused(NAME_CASE, id);
        assertRefused("DELETE FROM aml_case_step WHERE case_id = ?", id);
        assertRefused("DELETE FROM aml_evidence_pack WHERE case_id = ?", id);

        closedAgo(id, OTHERS_KEPT.plus(MOMENT));
        job.run();

        assertThat(rowsOf(id, alert)).as("no step, note, alert or pack is left").isZero();
        assertThat(published(EventCatalog.AML_CASE_RECORD_DELETED_V1, 1)).singleElement().asString()
                .contains(id.toString(), "system:aml-case-retention", "\"CASE\"");
        assertThat(script.run(Map.of(), copy, pack.manifestDigest().hex()).exitCode())
                .as("a downloaded copy is still provable").isEqualTo(VerificationScript.VERIFIED);
        assertRefused("DELETE FROM aml_record_deletion WHERE record_id = ?", id);
    }

    /** The parties' own job erases and counts them; the record does not take them along unseen. */
    @Test
    void aCaseWithPartiesStillKept_waitsForTheirErasure() {
        AlertId alert = alert();
        CaseId id = closedCase(alert, ClosureOutcome.TRUE_POSITIVE_NO_REPORT, ClosureReason.PURPOSE_DOCUMENTED);
        holdJob.run();
        closedAgo(id, OTHERS_KEPT.plus(MOMENT));

        job.run();
        assertThat(rowsOf(id, alert)).isGreaterThan(0);

        partyRetention.run();
        job.run();
        assertThat(rowsOf(id, alert)).isZero();
    }

    @Test
    void anUnclosedCase_andAnUndecidedDismissal_areNeverDeleted() {
        AlertId examined = alert();
        CaseId open = work.open(examined, ANALYST).id();
        AlertId unreviewed = alert();
        dismissals.dismiss(unreviewed, DismissalReason.DATA_ERROR, NOTE, ANALYST);
        dismissedAgo(unreviewed, OTHERS_KEPT.multipliedBy(2), true);

        job.run();

        assertThat(rowsOf(open, examined)).isGreaterThan(0);
        assertThat(rowsOf(open, unreviewed)).isGreaterThan(0);
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO aml_record_deletion (kind, record_id, decided_at, deleted_at) "
                + "VALUES ('ALERT', ?, now() - interval '9 years', now())").param(unreviewed.value()).update())
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void aDismissedAlert_isDeletedAfter8Years_withItsNote() {
        AlertId dismissed = alert();
        dismissals.dismiss(dismissed, DismissalReason.DATA_ERROR, NOTE, ANALYST);
        CaseId none = new CaseId(UUID.randomUUID());

        dismissedAgo(dismissed, OTHERS_KEPT.minus(MOMENT), false);
        job.run();
        assertThat(rowsOf(none, dismissed)).isGreaterThan(0);

        dismissedAgo(dismissed, OTHERS_KEPT.plus(MOMENT), false);
        job.run();
        assertThat(rowsOf(none, dismissed)).isZero();
        assertThat(published(EventCatalog.AML_CASE_RECORD_DELETED_V1, 1)).singleElement().asString()
                .contains(dismissed.toString(), "DISMISSED_ALERT");
    }

    private CaseId closedCase(ClosureOutcome outcome, ClosureReason reason) {
        return closedCase(alert(), outcome, reason);
    }

    private CaseId closedCase(AlertId alert, ClosureOutcome outcome, ClosureReason reason) {
        CaseId id = work.open(alert, ANALYST).id();
        work.assign(id, ANALYST);
        AmlCase pending = work.proposeClosure(id, outcome, reason, NOTE, ANALYST);
        return closures.approve(id, pending.version(), SUPERVISOR).id();
    }

    private AlertId alert() {
        RuleDefinition rule = rulesInForce.definitionOf(StructuringParameters.RULE);
        Instant now = clock.instant();
        TransferId transfer = new TransferId(UUID.randomUUID());
        holdParties.hold(new EventId(UUID.randomUUID()), new TransferParties(transfer, now, PARTIES.sourceIban(),
                PARTIES.targetIban(), PARTIES.beneficiaryName()));
        Alert alert = new Alert(new AlertId(UUID.randomUUID()), rule.reference(), rule.digest(), account,
                List.of(new EventId(UUID.randomUUID())), List.of(transfer), new DetectionWindow(now, now), 1,
                TestRules.lira("98000"), TestRules.lira("50000"), rule.weight(), now);
        assertThat(alertStore.store(new EventId(UUID.randomUUID()), alert)).isTrue();
        return alert.alertId();
    }

    /** No case can be closed in the past, so the trigger that keeps closures as they are is off for a moment. */
    private void closedAgo(CaseId id, Duration age) {
        jdbc.sql("ALTER TABLE aml_case DISABLE TRIGGER aml_case_change_tg").update();
        jdbc.sql("UPDATE aml_case SET closed_at = ? WHERE case_id = ?")
                .params(Timestamp.from(clock.instant().minus(age)), id.value()).update();
        jdbc.sql("ALTER TABLE aml_case ENABLE TRIGGER aml_case_change_tg").update();
    }

    /** As {@link #closedAgo}, for a dismissal; whether it was sampled is chance otherwise. */
    private void dismissedAgo(AlertId id, Duration age, boolean sampled) {
        jdbc.sql("ALTER TABLE aml_alert_dismissal DISABLE TRIGGER aml_alert_dismissal_change_tg").update();
        jdbc.sql("UPDATE aml_alert_dismissal SET dismissed_at = ?, sampled = ? WHERE alert_id = ?")
                .params(Timestamp.from(clock.instant().minus(age)), sampled, id.value()).update();
        jdbc.sql("ALTER TABLE aml_alert_dismissal ENABLE TRIGGER aml_alert_dismissal_change_tg").update();
    }

    /** Every row of the case and the alert, whatever the table. */
    private long rowsOf(CaseId id, AlertId alert) {
        long ofTheCase = Stream.of("aml_case", "aml_case_step", "aml_case_alert", "aml_evidence_pack",
                "aml_evidence_key", "aml_evidence_notes_key")
                .mapToLong(table -> rows(table, "case_id", id.value())).sum();
        return ofTheCase + Stream.of("aml_alert", "aml_alert_trigger", "aml_alert_transfer", "aml_alert_dismissal",
                "aml_case_alert").mapToLong(table -> rows(table, "alert_id", alert.value())).sum();
    }

    private long rows(String table, String column, UUID id) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE " + column + " = ?").param(id)
                .query(Long.class).single();
    }

    /** The events of the type on this test's account once there are so many, each valid under its contract. */
    private List<String> published(EventCatalog definition, int expected) {
        List<String> events = new TopicClient(kafka.getBootstrapServers()).readUntil(definition.topic(),
                        received -> received.stream().filter(this::isOnThisAccount).count() >= expected).stream()
                .filter(this::isOnThisAccount).map(message -> TopicClient.text(message.value())).toList();
        assertThat(events).allSatisfy(event -> assertThat(contracts.validate(definition, event)).isEmpty());
        return events;
    }

    private boolean isOnThisAccount(ConsumerRecord<byte[], byte[]> message) {
        return account.toString().equals(TopicClient.text(message.key()));
    }

    private void assertRefused(String change, CaseId id) {
        assertThatThrownBy(() -> jdbc.sql(change).param(id.value()).update())
                .isInstanceOf(DataAccessException.class);
    }
}
