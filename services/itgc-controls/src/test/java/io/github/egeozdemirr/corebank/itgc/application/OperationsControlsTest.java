package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditChainCheck;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditIndexCheck.Deviation;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditIndexCheck;
import io.github.egeozdemirr.corebank.itgc.domain.operations.ReconciliationPolicy;
import io.github.egeozdemirr.corebank.itgc.domain.operations.ReconciliationRun;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OperationsControlsTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    @Test
    void theReconciliationControl_namesItsLimitAndJudgesByTheClock() {
        ReconciliationRun run = new ReconciliationRun(UUID.randomUUID(), NOW.minusSeconds(1), true, 1, 1);
        ReconciliationControl control = new ReconciliationControl(new ReconciliationPolicy(Duration.ofHours(26)),
                () -> List.of(run), Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(control.definition().id()).hasToString("ITGC-OPS-01");
        assertThat(control.definition().basis()).isEqualTo("reconciliation within PT26H");
        assertThat(control.examine().findings()).isEmpty();
        assertThat(control.examine().population().size()).isOne();
    }

    /** Its index is not asked: that it agrees with a broken chain would prove nothing. */
    @Test
    void theAuditTrailControl_reportsWhereTheChainBreaks_andGivesNoVerdictOnTheIndex() {
        AuditTrailControl control = new AuditTrailControl(() -> new AuditChainCheck(1,
                Optional.of(new AuditChainCheck.Break(2, "SEQUENCE_GAP"))), () -> {
                    throw new AssertionError("must not be asked");
                });

        Examination examination = control.examine();

        assertThat(control.definition().id()).hasToString("ITGC-OPS-02");
        assertThat(examination.findings()).singleElement()
                .satisfies(finding -> assertThat(finding.matter()).isEqualTo("SEQUENCE_GAP at record 2"));
        assertThat(examination.unavailableTests()).extracting(UnavailableTest::test).containsExactly(
                "AUDIT_INDEX_INCOMPLETE", "AUDIT_INDEX_UNFOUNDED", "AUDIT_MESSAGE_UNREADABLE");
    }

    @Test
    void theAuditTrailControl_testsTheIndexOfAChainThatHolds() {
        AuditTrailControl control = new AuditTrailControl(OperationsControlsTest::soundChain,
                () -> new AuditIndexCheck(5, new Deviation(2, 3), Deviation.NONE, Deviation.NONE, Map.of()));

        assertThat(control.examine().unavailableTests()).isEmpty();
        assertThat(control.examine().findings()).singleElement()
                .satisfies(finding -> assertThat(finding.code()).isEqualTo("AUDIT_INDEX_INCOMPLETE"));
    }

    @Test
    void anIndexWithoutAnAnswer_leavesOnlyItsOwnTestsOpen() {
        AuditTrailControl control = new AuditTrailControl(OperationsControlsTest::soundChain, () -> {
            throw new SourceUnavailableException(UnavailableReason.NO_ANSWER);
        });

        Examination examination = control.examine();

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.population().size()).as("the chain was tested").isOne();
        assertThat(examination.unavailableTests()).hasSize(3)
                .allSatisfy(test -> assertThat(test.reason()).isEqualTo(UnavailableReason.NO_ANSWER));
    }

    private static AuditChainCheck soundChain() {
        return new AuditChainCheck(5, Optional.empty());
    }
}
