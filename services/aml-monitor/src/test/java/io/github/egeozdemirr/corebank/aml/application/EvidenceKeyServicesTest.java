package io.github.egeozdemirr.corebank.aml.application;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.COLLEAGUE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOTE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.NOW;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.alertOn;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.by;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.casework.RecordRetention;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyDestruction;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyReveal;
import io.github.egeozdemirr.corebank.aml.domain.evidence.PackKeys;
import io.github.egeozdemirr.corebank.aml.domain.staff.AuditReasonRequiredException;
import io.github.egeozdemirr.corebank.aml.domain.staff.DataReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.InMemoryCasework;
import io.github.egeozdemirr.corebank.aml.support.InMemoryEvidence;
import io.github.egeozdemirr.corebank.aml.support.TestPackKeys;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A pack's key from the closure that makes it to its destruction (ADR-0034). */
class EvidenceKeyServicesTest {

    private static final DataReader OVERSEER = new DataReader(SUPERVISOR, true);
    private static final int BATCH = 10;

    private final InMemoryCasework casework = new InMemoryCasework();
    private final InMemoryEvidence evidence = InMemoryEvidence.withKnownRules();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final RecordCaseStepService steps = new RecordCaseStepService(casework,
            ConfiguredNameMatching.noteCheck(casework), casework);
    private final WorkCaseService work = new WorkCaseService(new CaseAlerts(casework, casework), casework, steps,
            clock);
    private final KeepEvidenceService packs = new KeepEvidenceService(new GatherEvidenceService(casework, casework,
            evidence, casework, casework), evidence, evidence, evidence, evidence, evidence);
    private final DecideClosureService closures = new DecideClosureService(casework, casework, steps, packs, clock);
    private final RevealEvidenceKeyService reveals = new RevealEvidenceKeyService(casework, evidence, evidence, clock);
    private final DestroyEvidenceKeysService destruction = new DestroyEvidenceKeysService(evidence, evidence,
            new PartyRetention(Duration.ofDays(90), Duration.ofDays(2922)),
            new RecordRetention(Duration.ofDays(2922)), clock);

    @Test
    void aClosure_makesAKeyForEachPart_givenForAReason_onRecord() {
        CaseId id = closedCase();
        DataReader assigned = new DataReader(ANALYST, false);

        EvidenceKey key = reveals.reveal(id, EvidencePart.PARTIES, RevealReason.DECISION_REVIEW, OVERSEER);

        assertThat(evidence.find(id)).isPresent();
        assertThat(reveals.reveal(id, EvidencePart.PARTIES, RevealReason.INVESTIGATION, assigned)).isEqualTo(key);
        assertThat(reveals.reveal(id, EvidencePart.NOTES, RevealReason.INVESTIGATION, assigned)).isNotEqualTo(key);
        assertThat(evidence.keyReveals()).hasSize(3).first().isEqualTo(new KeyReveal(id,
                casework.find(id).orElseThrow().account(), EvidencePart.PARTIES, RevealReason.DECISION_REVIEW,
                by(SUPERVISOR)));
    }

    @Test
    void anAuditor_isGivenTheNotesKey_forAnAuditSampleOnly() {
        CaseId id = closedCase();
        DataReader auditor = DataReader.auditor(COLLEAGUE);

        for (RevealReason notTheirs : List.of(RevealReason.DECISION_REVIEW, RevealReason.INVESTIGATION)) {
            assertThatThrownBy(() -> reveals.reveal(id, EvidencePart.NOTES, notTheirs, auditor))
                    .isInstanceOf(AuditReasonRequiredException.class).hasMessageContaining("AUDIT_SAMPLING");
        }
        assertThat(evidence.keyReveals()).isEmpty();

        assertThat(reveals.reveal(id, EvidencePart.NOTES, RevealReason.AUDIT_SAMPLING, auditor)).isNotNull();
        assertThat(evidence.keyReveals()).singleElement().satisfies(reveal -> {
            assertThat(reveal.part()).isEqualTo(EvidencePart.NOTES);
            assertThat(reveal.opened()).isEqualTo(by(COLLEAGUE));
        });
    }

    @Test
    void nobodyGetsTheKeyOfACaseThatIsNotTheirs_orOpen_orWhoseKeyIsGone() {
        CaseId id = closedCase();
        assertThatThrownBy(() -> reveals.reveal(id, EvidencePart.NOTES, RevealReason.INVESTIGATION,
                new DataReader(COLLEAGUE, false)))
                .isInstanceOf(CaseRefusedException.class);
        CaseId open = work.open(casework.store(alertOn(account())), ANALYST).id();
        assertThatThrownBy(() -> reveals.reveal(open, EvidencePart.NOTES, RevealReason.INVESTIGATION, OVERSEER))
                .hasMessageContaining("no evidence pack");

        assertThat(evidence.keyReveals()).isEmpty();

        evidence.loseKeys(EvidencePart.PARTIES);

        assertThatThrownBy(() -> reveals.reveal(id, EvidencePart.PARTIES, RevealReason.INVESTIGATION, OVERSEER))
                .isInstanceOf(CaseRefusedException.class).hasMessageContaining("not kept");
        assertThat(reveals.reveal(id, EvidencePart.NOTES, RevealReason.INVESTIGATION, OVERSEER)).isNotNull();
        assertThat(evidence.find(id)).as("the pack outlives its key").isPresent();
    }

    @Test
    void everyDestruction_isAnnounced() {
        AmlCase closed = casework.find(closedCase()).orElseThrow();
        KeyDestruction parties = new KeyDestruction(closed.id(), closed.account(), EvidencePart.PARTIES,
                ClosureOutcome.FALSE_POSITIVE, NOW.minus(Duration.ofDays(90)), NOW);
        KeyDestruction notes = new KeyDestruction(closed.id(), closed.account(), EvidencePart.NOTES,
                ClosureOutcome.FALSE_POSITIVE, NOW.minus(Duration.ofDays(2922)), NOW);
        evidence.makeDue(parties);
        evidence.makeDue(notes);

        assertThat(destruction.destroyDueOfParties(BATCH)).isOne();
        assertThat(destruction.destroyDueOfNotes(BATCH)).isOne();
        assertThat(destruction.destroyDueOfParties(BATCH) + destruction.destroyDueOfNotes(BATCH)).isZero();
        assertThat(evidence.keyDestructions()).containsExactly(parties, notes);
    }

    /**
     * The supervisor sees an error; whoever watches the service has to see it too, or the case stays open unnoticed.
     */
    @Test
    void aPackThatFails_undoesTheClosure_andIsReported() {
        AmlCase pending = pendingCase();
        evidence.failToPack();

        assertThatThrownBy(() -> closures.approve(pending.id(), pending.version(), SUPERVISOR))
                .isInstanceOf(IllegalStateException.class);

        assertThat(evidence.failures()).containsExactly(pending.id());
        assertThat(evidence.announced()).isEmpty();
    }

    @Test
    void aKey_hidesItself_andIsNothingButAKey() {
        EvidenceKey key = TestPackKeys.randomKey();

        assertThat(key).isNotEqualTo(TestPackKeys.randomKey()).isEqualTo(new EvidenceKey(key.hex()))
                .hasSameHashCodeAs(new EvidenceKey(key.hex()));
        assertThat(key.toString()).doesNotContain(key.hex());
        assertThatIllegalArgumentException().isThrownBy(() -> new EvidenceKey("0F"));
        assertThatIllegalArgumentException().isThrownBy(() -> new PackKeys(key, new EvidenceKey(key.hex())));
        assertThatIllegalArgumentException().isThrownBy(() -> new KeyDestruction(pendingCase().id(), account(),
                EvidencePart.NOTES, ClosureOutcome.FALSE_POSITIVE, NOW, NOW.minusSeconds(1)));
    }

    private CaseId closedCase() {
        AmlCase pending = pendingCase();
        AmlCase closed = closures.approve(pending.id(), pending.version(), SUPERVISOR);
        assertThat(closed.status()).isEqualTo(CaseStatus.CLOSED);
        return closed.id();
    }

    private AmlCase pendingCase() {
        CaseId id = work.open(casework.store(alertOn(account())), ANALYST).id();
        work.assign(id, ANALYST);
        return work.proposeClosure(id, ClosureOutcome.FALSE_POSITIVE, ClosureReason.DATA_ERROR, NOTE, ANALYST);
    }
}
