package io.github.egeozdemirr.corebank.account.infrastructure.persistence;

import io.github.egeozdemirr.corebank.account.application.port.ReconciliationSnapshotReader;
import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import io.github.egeozdemirr.corebank.account.domain.money.Currencies;
import io.github.egeozdemirr.corebank.account.domain.money.Money;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.Imbalance;
import io.github.egeozdemirr.corebank.account.domain.reconciliation.ReconciliationFindings;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The reconciliation's checks in SQL (ADR-0023). Each check is one aggregate query over the ledger's signed lines
 * (credits positive, debits negative: the view {@code ledger_signed_line}, V13). Funding accounts, whose balance is the
 * ledger itself (ADR-0003), are covered by the per-currency total. Every query orders its rows, so a run lists its
 * findings in a stable order.
 */
@Repository
class JdbcReconciliationSnapshotReader implements ReconciliationSnapshotReader {

    private static final String COUNT_CUSTOMER_ACCOUNTS =
            "SELECT COUNT(*) FROM account WHERE account_type = 'CUSTOMER'";

    private static final String COUNT_POSTINGS = "SELECT COUNT(*) FROM posting";

    private static final String ACCOUNT_IMBALANCES = """
            SELECT a.id, a.currency, a.balance, COALESCE(SUM(l.signed_amount), 0) AS ledger_balance
              FROM account a
              LEFT JOIN ledger_signed_line l ON l.account_id = a.id
             WHERE a.account_type = 'CUSTOMER'
             GROUP BY a.id, a.currency, a.balance
            HAVING a.balance <> COALESCE(SUM(l.signed_amount), 0)
             ORDER BY a.id
            """;

    private static final String CURRENCY_IMBALANCES = """
            SELECT currency, SUM(signed_amount) AS total
              FROM ledger_signed_line
             GROUP BY currency
            HAVING SUM(signed_amount) <> 0
             ORDER BY currency
            """;

    private static final String POSTING_IMBALANCES = """
            SELECT posting_id, currency, SUM(signed_amount) AS total
              FROM ledger_signed_line
             GROUP BY posting_id, currency
            HAVING SUM(signed_amount) <> 0
             ORDER BY posting_id, currency
            """;

    private final JdbcClient jdbcClient;

    JdbcReconciliationSnapshotReader(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Joins the caller's transaction, which must be repeatable read: see the port. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ReconciliationFindings readFindings() {
        requireRepeatableRead();
        List<Imbalance> imbalances = new ArrayList<>();
        imbalances.addAll(jdbcClient.sql(ACCOUNT_IMBALANCES).query((row, rowNumber) -> accountImbalance(row)).list());
        imbalances.addAll(jdbcClient.sql(CURRENCY_IMBALANCES).query((row, rowNumber) -> currencyImbalance(row)).list());
        imbalances.addAll(jdbcClient.sql(POSTING_IMBALANCES).query((row, rowNumber) -> postingImbalance(row)).list());
        return new ReconciliationFindings(count(COUNT_CUSTOMER_ACCOUNTS), count(COUNT_POSTINGS), imbalances);
    }

    private static void requireRepeatableRead() {
        Integer isolation = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel();
        if (isolation == null || isolation != Connection.TRANSACTION_REPEATABLE_READ) {
            throw new IllegalStateException("The reconciliation's checks need one repeatable-read snapshot");
        }
    }

    private long count(String sql) {
        return jdbcClient.sql(sql).query(Long.class).single();
    }

    private static Imbalance accountImbalance(ResultSet row) throws SQLException {
        Currency currency = Currencies.fromCode(row.getString("currency"));
        return Imbalance.ofAccount(new AccountId(row.getObject("id", UUID.class)),
                Money.of(row.getBigDecimal("ledger_balance"), currency),
                Money.of(row.getBigDecimal("balance"), currency));
    }

    private static Imbalance currencyImbalance(ResultSet row) throws SQLException {
        return Imbalance.ofCurrency(totalOf(row));
    }

    private static Imbalance postingImbalance(ResultSet row) throws SQLException {
        return Imbalance.ofPosting(new PostingId(row.getObject("posting_id", UUID.class)), totalOf(row));
    }

    private static Money totalOf(ResultSet row) throws SQLException {
        return Money.of(row.getBigDecimal("total"), Currencies.fromCode(row.getString("currency")));
    }
}
