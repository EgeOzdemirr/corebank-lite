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
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseReader;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyDestruction;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyReveal;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.support.InMemoryCasework;
import io.github.egeozdemirr.corebank.aml.support.InMemoryEvidence;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** A pack's key from the closure that makes it to its destruction (ADR-0034). */
class EvidenceKeyServicesTest {

    private static final CaseReader OVERSEER = new CaseReader(SUPERVISOR, true);
    private static final int BATCH = 10;

    private final InMemoryCasework casework = new InMemoryCasework();
    private final InMemoryEvidence evidence = InMemoryEvidence.withKnownRules();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final WorkCaseService work = new WorkCaseService(new CaseAlerts(casework, casework), casework, casework,
            casework, clock);
    private final KeepEvidenceService packs = new KeepEvidenceService(new GatherEvidenceService(casework, casework,
            evidence, casework, casework), evidence, evidence, evidence, evidence, evidence);
    private final DecideClosureService closures = new DecideClosureService(casework, casework, casework, casework,
            packs, clock);
    private final RevealEvidenceKeyService reveals = new RevealEvidenceKeyService(casework, evidence, evidence, clock);
    private final DestroyEvidenceKeysService destruction = new DestroyEvidenceKeysService(evidence, evidence,
            new PartyRetention(Duration.ofDays(90), Duration.ofDays(2922)), clock);

    @Test
    void aClosure_makesAKey_whichIsGivenForAReason_onRecord() {
        CaseId id = closedCase();
        CaseReader assigned = new CaseReader(ANALYST, false);

        EvidenceKey key = reveals.reveal(id, RevealReason.DECISION_REVIEW, OVERSEER);

        assertThat(evidence.find(id)).isPresent();
        assertThat(reveals.reveal(id, RevealReason.INVESTIGATION, assigned)).isEqualTo(key);
        assertThat(evidence.keyReveals()).hasSize(2).first().isEqualTo(new KeyReveal(id,
                casework.find(id).orElseThrow().account(), RevealReason.DECISION_REVIEW, by(SUPERVISOR)));
    }

    @Test
    void nobodyGetsTheKeyOfACaseThatIsNotTheirs_orOpen_orWhoseKeyIsGone() {
        CaseId id = closedCase();
        assertThatThrownBy(() -> reveals.reveal(id, RevealReason.INVESTIGATION, new CaseReader(COLLEAGUE, false)))
                .isInstanceOf(CaseRefusedException.class);
        CaseId open = work.open(casework.store(alertOn(account())), ANALYST).id();
        assertThatThrownBy(() -> reveals.reveal(open, RevealReason.INVESTIGATION, OVERSEER))
                .hasMessageContaining("no evidence pack");

        evidence.loseKeys();

        assertThatThrownBy(() -> reveals.reveal(id, RevealReason.INVESTIGATION, OVERSEER))
                .isInstanceOf(CaseRefusedException.class).hasMessageContaining("not kept");
        assertThat(evidence.keyReveals()).isEmpty();
        assertThat(packs.packOf(id)).as("the pack outlives its key").isNotNull();
    }

    @Test
    void everyDestruction_isAnnounced() {
        AmlCase closed = casework.find(closedCase()).orElseThrow();
        KeyDestruction due = new KeyDestruction(closed.id(), closed.account(), ClosureOutcome.FALSE_POSITIVE,
                NOW.minus(Duration.ofDays(90)), NOW);
        evidence.makeDue(due);

        assertThat(destruction.destroyDue(BATCH)).isOne();
        assertThat(destruction.destroyDue(BATCH)).isZero();
        assertThat(evidence.keyDestructions()).containsExactly(due);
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
    void aKey_isRandom_hidesItself_andIsNothingButAKey() {
        EvidenceKey key = EvidenceKey.random();

        assertThat(key).isNotEqualTo(EvidenceKey.random()).isEqualTo(new EvidenceKey(key.hex()))
                .hasSameHashCodeAs(new EvidenceKey(key.hex()));
        assertThat(key.toString()).doesNotContain(key.hex());
        assertThatIllegalArgumentException().isThrownBy(() -> new EvidenceKey("0F"));
        assertThatIllegalArgumentException().isThrownBy(() -> new KeyDestruction(pendingCase().id(), account(),
                ClosureOutcome.FALSE_POSITIVE, NOW, NOW.minusSeconds(1)));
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
