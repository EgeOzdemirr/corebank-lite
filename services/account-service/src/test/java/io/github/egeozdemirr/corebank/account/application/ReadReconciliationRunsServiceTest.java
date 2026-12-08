package io.github.egeozdemirr.corebank.account.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.account.application.port.ReconciliationRunReader;
import io.github.egeozdemirr.corebank.account.domain.exception.ReconciliationRunNotFoundException;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationFindings;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRun;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunId;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunSummary;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ReadReconciliationRunsServiceTest {

    private static final Instant FIRST_NIGHT = Instant.parse("2026-12-06T23:00:00Z");
    private static final Instant SECOND_NIGHT = Instant.parse("2026-12-07T23:00:00Z");

    private final ReconciliationRun older = run(FIRST_NIGHT);
    private final ReconciliationRun newer = run(SECOND_NIGHT);
    private final ReadReconciliationRunsService service =
            new ReadReconciliationRunsService(new InMemoryRuns(List.of(older, newer)));

    @Test
    void listRuns_isNewestFirstAndPaged() {
        PageResult<ReconciliationRunSummary> firstPage = service.listRuns(new PageQuery(0, 1));
        PageResult<ReconciliationRunSummary> secondPage = service.listRuns(new PageQuery(1, 1));

        assertThat(firstPage.items()).containsExactly(newer.summary());
        assertThat(secondPage.items()).containsExactly(older.summary());
        assertThat(firstPage.totalItems()).isEqualTo(2);
    }

    @Test
    void getRun_returnsTheRun() {
        assertThat(service.getRun(older.id())).isEqualTo(older);
    }

    @Test
    void getRun_ofUnknownRun_isNotFound() {
        assertThatThrownBy(() -> service.getRun(ReconciliationRunId.newId()))
                .isInstanceOf(ReconciliationRunNotFoundException.class)
                .hasMessageStartingWith("Reconciliation run not found");
    }

    private static ReconciliationRun run(Instant startedAt) {
        return new ReconciliationRun(ReconciliationRunId.newId(), startedAt, startedAt.plusSeconds(2),
                SystemActor.RECONCILIATION.principal(), new ReconciliationFindings(1, 1, List.of()));
    }

    private record InMemoryRuns(List<ReconciliationRun> runs) implements ReconciliationRunReader {

        @Override
        public Optional<ReconciliationRunSummary> findLatest() {
            return newestFirst().findFirst();
        }

        @Override
        public PageResult<ReconciliationRunSummary> listNewestFirst(PageQuery pageQuery) {
            List<ReconciliationRunSummary> page = newestFirst()
                    .skip((long) pageQuery.page() * pageQuery.size()).limit(pageQuery.size()).toList();
            return new PageResult<>(page, pageQuery.page(), pageQuery.size(), runs.size());
        }

        @Override
        public Optional<ReconciliationRun> findById(ReconciliationRunId runId) {
            return runs.stream().filter(run -> run.id().equals(runId)).findFirst();
        }

        private Stream<ReconciliationRunSummary> newestFirst() {
            return runs.stream().map(ReconciliationRun::summary)
                    .sorted(Comparator.comparing(ReconciliationRunSummary::finishedAt).reversed());
        }
    }
}
