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
import io.github.egeozdemirr.corebank.aml.application.EvidenceKeys;
import io.github.egeozdemirr.corebank.aml.application.HoldPartiesService;
import io.github.egeozdemirr.corebank.aml.application.KeepEvidenceService;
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
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseReader;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.StructuringParameters;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.kafka.KafkaContainer;

/**
 * What is left of a closed case when its retention periods end, against a real database and broker (ADR-0034): the key
 * goes, on record and never early, and the pack stays provable.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class CaseRetentionIT {

    private static final Duration FALSE_POSITIVE_KEPT = Duration.ofDays(90);
    private static final Duration OTHERS_KEPT = Duration.ofDays(2922);
    private static final Duration MOMENT = Duration.ofMinutes(5);
    private static final CaseReader OVERSEER = new CaseReader(SUPERVISOR, true);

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
    private KeepEvidenceService evidence;
    @Autowired
    private EvidenceKeys keys;
    @Autowired
    private RevealEvidenceKeyService reveals;
    @Autowired
    private CaseRetentionJob job;
    @Autowired
    private Clock clock;

    @TempDir
    private Path directory;

    private final ContractSchemaValidator contracts = new ContractSchemaValidator();
    private final AccountId account = account();

    /** The same bytes before and after: what changes is that nobody can read the notes and parties in them any more. */
    @Test
    void aFalsePositivesKey_isDestroyedAfter90Days_andThePackStaysProvable() {
        CaseId id = closedCase(ClosureOutcome.FALSE_POSITIVE, ClosureReason.DATA_ERROR);
        EvidencePack pack = evidence.packOf(id);
        VerificationScript script = new VerificationScript(directory);
        String file = script.save(pack.content()).toString();
        String digest = pack.manifestDigest().hex();
        String key = reveals.reveal(id, RevealReason.DECISION_REVIEW, OVERSEER).hex();
        Result opened = script.run(Map.of(VerificationScript.KEY, key), VerificationScript.OPEN, file, digest);
        assertThat(opened.exitCode()).as(opened.output()).isEqualTo(VerificationScript.VERIFIED);
        assertThat(opened.output()).as("the parties were still in the hold").contains(TEXT,
                PARTIES.beneficiaryName().value());

        closedAgo(id, FALSE_POSITIVE_KEPT.minus(MOMENT));
        job.run();
        assertThat(keys.keyOf(id)).as("a day too early").isPresent();
        assertRefused("DELETE FROM aml_evidence_key WHERE case_id = ?", id);

        closedAgo(id, FALSE_POSITIVE_KEPT.plus(MOMENT));
        job.run();

        assertThat(keys.keyOf(id)).isEmpty();
        assertThatThrownBy(() -> reveals.reveal(id, RevealReason.DECISION_REVIEW, OVERSEER))
                .isInstanceOf(CaseRefusedException.class).hasMessageContaining("not kept");
        assertThat(evidence.packOf(id).content()).isEqualTo(pack.content());
        assertThat(script.run(Map.of(), script.save(evidence.packOf(id).content()).toString(), digest).exitCode())
                .isEqualTo(VerificationScript.VERIFIED);
        assertThat(published(EventCatalog.AML_EVIDENCE_KEY_REVEALED_V1)).singleElement().asString()
                .contains(id.toString(), SUPERVISOR.value(), "DECISION_REVIEW").doesNotContain(key);
        assertThat(published(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1)).singleElement().asString()
                .contains(id.toString(), "system:aml-case-retention", "FALSE_POSITIVE").doesNotContain(key);
    }

    @Test
    void anyOtherKey_isKeptFor8Years() {
        CaseId id = closedCase(ClosureOutcome.TRUE_POSITIVE_NO_REPORT, ClosureReason.PURPOSE_DOCUMENTED);
        closedAgo(id, OTHERS_KEPT.minus(MOMENT));

        job.run();
        assertThat(keys.keyOf(id)).isPresent();
        assertRefused("DELETE FROM aml_evidence_key WHERE case_id = ?", id);
        assertRefused("UPDATE aml_evidence_key SET encrypted_key = '\\x01' WHERE case_id = ?", id);

        closedAgo(id, OTHERS_KEPT.plus(MOMENT));
        job.run();
        assertThat(keys.keyOf(id)).isEmpty();
    }

    private CaseId closedCase(ClosureOutcome outcome, ClosureReason reason) {
        CaseId id = work.open(alert(), ANALYST).id();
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

    /** The first event of the type on this test's account, valid under its contract. */
    private List<String> published(EventCatalog definition) {
        List<String> events = new TopicClient(kafka.getBootstrapServers()).readUntil(definition.topic(),
                        received -> received.stream().anyMatch(message -> account.toString()
                                .equals(TopicClient.text(message.key())))).stream()
                .filter(message -> account.toString().equals(TopicClient.text(message.key())))
                .map(message -> TopicClient.text(message.value())).toList();
        assertThat(events).allSatisfy(event -> assertThat(contracts.validate(definition, event)).isEmpty());
        return events;
    }

    private void assertRefused(String change, CaseId id) {
        assertThatThrownBy(() -> jdbc.sql(change).param(id.value()).update())
                .isInstanceOf(DataAccessException.class);
    }
}
