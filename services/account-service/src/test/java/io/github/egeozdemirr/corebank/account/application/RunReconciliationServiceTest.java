package io.github.egeozdemirr.corebank.account.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.money.Money;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.Imbalance;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationFindings;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRun;
import io.github.egeozdemirr.corebank.account.support.MutableClock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;

class RunReconciliationServiceTest {

    private static final Instant STARTED = Instant.parse("2026-12-08T23:00:00Z");
    private static final Instant FINISHED = STARTED.plusSeconds(3);
    private static final Currency TRY = Currency.getInstance("TRY");

    private final MutableClock clock = new MutableClock(STARTED);
    private final List<ReconciliationRun> recorded = new ArrayList<>();

    @Test
    void balancedBooks_areRecordedAsABalancedRunOfTheSystemActor() {
        RunReconciliationService service = serviceFinding(new ReconciliationFindings(5, 9, List.of()));

        ReconciliationRun run = service.reconcile();

        assertThat(run.balanced()).isTrue();
        assertThat(run.actor()).isEqualTo("system:reconciliation");
        assertThat(run.startedAt()).isEqualTo(STARTED);
        assertThat(run.finishedAt()).isEqualTo(FINISHED);
        assertThat(run.findings().accountsChecked()).isEqualTo(5);
        assertThat(recorded).containsExactly(run);
    }

    @Test
    void imbalances_areRecordedAndNothingIsCorrected() {
        Imbalance imbalance = Imbalance.ofAccount(AccountId.newId(), Money.of("10", TRY), Money.of("11", TRY));
        RunReconciliationService service = serviceFinding(new ReconciliationFindings(1, 1, List.of(imbalance)));

        ReconciliationRun run = service.reconcile();

        assertThat(run.balanced()).isFalse();
        assertThat(run.imbalances()).containsExactly(imbalance);
        assertThat(recorded).containsExactly(run);
    }

    @Test
    void everyRun_hasItsOwnId() {
        RunReconciliationService service = serviceFinding(new ReconciliationFindings(0, 0, List.of()));

        ReconciliationRun first = service.reconcile();
        ReconciliationRun second = service.reconcile();

        assertThat(first.id()).isNotEqualTo(second.id());
    }

    /** The clock moves while the snapshot is read, so the run's start and finish differ. */
    private RunReconciliationService serviceFinding(ReconciliationFindings findings) {
        return new RunReconciliationService(() -> {
            ReconciliationFindings result = findings;
            clock.setInstant(FINISHED);
            return result;
        }, recorded::add, clock);
    }
}
