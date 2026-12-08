package io.github.egeozdemirr.corebank.account.domain.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.account.domain.money.Money;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReconciliationRunTest {

    private static final Instant STARTED = Instant.parse("2026-12-08T23:00:00Z");
    private static final Instant FINISHED = STARTED.plusSeconds(4);
    private static final String ACTOR = "system:reconciliation";
    private static final Currency TRY = Currency.getInstance("TRY");

    @Test
    void runWithoutFindings_isBalanced() {
        ReconciliationRun run = run(new ReconciliationFindings(12, 30, List.of()));

        assertThat(run.balanced()).isTrue();
        assertThat(run.imbalances()).isEmpty();
        ReconciliationRunSummary summary = run.summary();
        assertThat(summary.balanced()).isTrue();
        assertThat(summary.accountsChecked()).isEqualTo(12);
        assertThat(summary.postingsChecked()).isEqualTo(30);
        assertThat(summary.imbalances()).isEqualTo(new ImbalanceCounts(0, 0, 0));
        assertThat(summary.actor()).isEqualTo(ACTOR);
        assertThat(summary.startedAt()).isEqualTo(STARTED);
        assertThat(summary.finishedAt()).isEqualTo(FINISHED);
    }

    @Test
    void runWithFindings_isNotBalancedAndCountsThem() {
        ReconciliationRun run = run(new ReconciliationFindings(1, 1,
                List.of(Imbalance.ofCurrency(Money.of("0.10", TRY)))));

        assertThat(run.balanced()).isFalse();
        assertThat(run.summary().balanced()).isFalse();
        assertThat(run.summary().imbalances()).isEqualTo(new ImbalanceCounts(0, 1, 0));
    }

    @Test
    void findings_areCopied() {
        List<Imbalance> imbalances = new ArrayList<>();
        ReconciliationFindings findings = new ReconciliationFindings(0, 0, imbalances);

        imbalances.add(Imbalance.ofCurrency(Money.of("0.10", TRY)));

        assertThat(findings.imbalances()).isEmpty();
    }

    @Test
    void invalidRuns_areRefused() {
        ReconciliationFindings none = new ReconciliationFindings(0, 0, List.of());
        ReconciliationRunId id = ReconciliationRunId.newId();

        assertThatThrownBy(() -> new ReconciliationRun(id, FINISHED, STARTED, ACTOR, none))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReconciliationRun(id, STARTED, FINISHED, " ", none))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReconciliationFindings(-1, 0, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static ReconciliationRun run(ReconciliationFindings findings) {
        return new ReconciliationRun(ReconciliationRunId.newId(), STARTED, FINISHED, ACTOR, findings);
    }
}
