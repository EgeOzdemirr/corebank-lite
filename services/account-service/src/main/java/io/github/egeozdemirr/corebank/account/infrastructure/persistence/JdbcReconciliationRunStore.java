package io.github.egeozdemirr.corebank.account.infrastructure.persistence;

import io.github.egeozdemirr.corebank.account.application.port.ReconciliationRunReader;
import io.github.egeozdemirr.corebank.account.application.port.ReconciliationRunWriter;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.Imbalance;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ImbalanceCounts;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRun;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunId;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationRunSummary;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reconciliation runs in {@code reconciliation_run} and their findings in {@code reconciliation_imbalance}, both
 * append-only in the database (V13). A run row carries its counts per check, so a summary is one row.
 */
@Repository
class JdbcReconciliationRunStore implements ReconciliationRunWriter, ReconciliationRunReader {

    private static final String INSERT_RUN = """
            INSERT INTO reconciliation_run (id, started_at, finished_at, actor, accounts_checked, postings_checked,
                                            account_imbalances, currency_imbalances, posting_imbalances)
            VALUES (:id, :startedAt, :finishedAt, :actor, :accountsChecked, :postingsChecked,
                    :accountImbalances, :currencyImbalances, :postingImbalances)
            """;

    private static final String INSERT_IMBALANCE = """
            INSERT INTO reconciliation_imbalance (run_id, line_number, check_type, subject, currency, expected,
                                                  recorded)
            VALUES (:runId, :lineNumber, :checkType, :subject, :currency, :expected, :recorded)
            """;

    private static final String SELECT_LATEST = """
            SELECT id, started_at, finished_at, actor, accounts_checked, postings_checked,
                   account_imbalances, currency_imbalances, posting_imbalances
              FROM reconciliation_run
             ORDER BY finished_at DESC, id DESC
             LIMIT 1
            """;

    private final JdbcClient jdbcClient;

    JdbcReconciliationRunStore(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** The run and its findings commit together or not at all. */
    @Override
    @Transactional
    public void record(ReconciliationRun run) {
        ImbalanceCounts counts = ImbalanceCounts.of(run.imbalances());
        jdbcClient.sql(INSERT_RUN)
                .param("id", run.id().value())
                .param("startedAt", Timestamp.from(run.startedAt()))
                .param("finishedAt", Timestamp.from(run.finishedAt()))
                .param("actor", run.actor())
                .param("accountsChecked", run.findings().accountsChecked())
                .param("postingsChecked", run.findings().postingsChecked())
                .param("accountImbalances", counts.accountBalances())
                .param("currencyImbalances", counts.currencyTotals())
                .param("postingImbalances", counts.postingTotals())
                .update();
        List<Imbalance> imbalances = run.imbalances();
        for (int index = 0; index < imbalances.size(); index++) {
            insertImbalance(run.id(), index + 1, imbalances.get(index));
        }
    }

    @Override
    public Optional<ReconciliationRunSummary> findLatest() {
        return jdbcClient.sql(SELECT_LATEST).query((row, rowNumber) -> summary(row)).optional();
    }

    private void insertImbalance(ReconciliationRunId runId, int lineNumber, Imbalance imbalance) {
        jdbcClient.sql(INSERT_IMBALANCE)
                .param("runId", runId.value())
                .param("lineNumber", lineNumber)
                .param("checkType", imbalance.check().name())
                .param("subject", imbalance.subject())
                .param("currency", imbalance.expected().currency().getCurrencyCode())
                .param("expected", imbalance.expected().amount())
                .param("recorded", imbalance.recorded().amount())
                .update();
    }

    private static ReconciliationRunSummary summary(ResultSet row) throws SQLException {
        return new ReconciliationRunSummary(
                new ReconciliationRunId(row.getObject("id", UUID.class)),
                row.getTimestamp("started_at").toInstant(),
                row.getTimestamp("finished_at").toInstant(),
                row.getString("actor"),
                row.getLong("accounts_checked"),
                row.getLong("postings_checked"),
                new ImbalanceCounts(row.getInt("account_imbalances"), row.getInt("currency_imbalances"),
                        row.getInt("posting_imbalances")));
    }
}
