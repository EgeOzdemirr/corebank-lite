package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditChainCheck;
import io.github.egeozdemirr.corebank.itgc.domain.operations.ReconciliationPolicy;
import io.github.egeozdemirr.corebank.itgc.domain.operations.ReconciliationRun;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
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

    @Test
    void theAuditTrailControl_reportsWhereTheChainBreaks() {
        AuditTrailControl control = new AuditTrailControl(() -> new AuditChainCheck(1,
                Optional.of(new AuditChainCheck.Break(2, "SEQUENCE_GAP"))));

        assertThat(control.definition().id()).hasToString("ITGC-OPS-02");
        assertThat(control.examine().findings()).singleElement()
                .satisfies(finding -> assertThat(finding.matter()).isEqualTo("SEQUENCE_GAP at record 2"));
    }
}
