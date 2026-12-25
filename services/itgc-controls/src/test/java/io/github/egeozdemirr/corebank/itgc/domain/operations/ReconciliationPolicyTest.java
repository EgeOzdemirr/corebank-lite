package io.github.egeozdemirr.corebank.itgc.domain.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReconciliationPolicyTest {

    private static final Duration WITHIN = Duration.ofHours(26);
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");
    private static final AuditPeriod PERIOD =
            new AuditPeriod(1, LocalDate.of(2026, 12, 9), ZoneOffset.UTC, "a reason");

    private final ReconciliationPolicy policy = new ReconciliationPolicy(WITHIN);

    @Test
    void aBalancedRunWithinTheLimit_isNoFinding() {
        Examination examination = policy.examine(List.of(run(NOW.minus(WITHIN), true)), NOW);

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.evidence()).isEmpty();
        assertThat(examination.population().items()).singleElement().satisfies(item -> assertThat(item.facts())
                .containsEntry("balanced", "true").containsEntry("accountsChecked", "3")
                .containsEntry("postingsChecked", "7"));
    }

    @Test
    void aRunOlderThanTheLimit_isAFinding() {
        assertThat(codes(run(NOW.minus(WITHIN).minusMillis(1), true)))
                .containsExactly(ReconciliationPolicy.NOT_RECENT);
    }

    /** Nothing on record is no proof that there was nothing to compare. */
    @Test
    void noRunAtAll_isAFinding() {
        assertThat(codes()).containsExactly(ReconciliationPolicy.NOT_RECENT);
    }

    @Test
    void theLatestRunDecides_whateverTheirOrder() {
        ReconciliationRun older = run(NOW.minus(Duration.ofHours(25)), true);
        ReconciliationRun latest = run(NOW.minus(Duration.ofHours(1)), false);

        assertThat(codes(older, latest)).containsExactly(ReconciliationPolicy.NOT_BALANCED);
        assertThat(codes(latest, older)).containsExactly(ReconciliationPolicy.NOT_BALANCED);
    }

    @Test
    void aDifferenceThatWasPutRight_isInTheReportButNoFinding() {
        ReconciliationRun unbalanced = run(NOW.minus(Duration.ofHours(25)), false);

        Examination examination = policy.examine(List.of(run(NOW.minusSeconds(1), true), unbalanced), NOW);

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.evidence()).singleElement().satisfies(line -> {
            assertThat(line.kind()).isEqualTo(ReconciliationPolicy.UNBALANCED_RUN);
            assertThat(line.item().subject().id()).isEqualTo(unbalanced.id().toString());
        });
    }

    /** The same open difference is one finding from night to night, not a new one for every run. */
    @Test
    void theNextUnbalancedRun_isTheSameFinding() {
        Finding tonight = policy.examine(List.of(run(NOW, false)), NOW).findings().getFirst();
        Finding tomorrow = policy.examine(List.of(run(NOW.plusSeconds(1), false)), NOW).findings().getFirst();

        assertThat(tomorrow).isEqualTo(tonight);
    }

    /** What is wrong today counts today, even if the last run was before the audit period. */
    @Test
    void aReconciliationThatStoppedBeforeThePeriod_countsInThePeriod() {
        Examination examination = policy.examine(List.of(run(Instant.parse("2026-12-01T02:00:00Z"), false)), NOW);

        assertThat(examination.within(PERIOD).findings()).extracting(Finding::code)
                .containsExactly(ReconciliationPolicy.NOT_RECENT, ReconciliationPolicy.NOT_BALANCED);
        assertThat(examination.within(PERIOD).population().size()).isZero();
        assertThat(examination.before(PERIOD).populationSize()).isOne();
    }

    @Test
    void aLimitMustBePositive() {
        assertThatThrownBy(() -> new ReconciliationPolicy(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private List<String> codes(ReconciliationRun... runs) {
        return policy.examine(List.of(runs), NOW).findings().stream().map(Finding::code).toList();
    }

    private static ReconciliationRun run(Instant finishedAt, boolean balanced) {
        return new ReconciliationRun(UUID.randomUUID(), finishedAt, balanced, 3, 7);
    }
}
