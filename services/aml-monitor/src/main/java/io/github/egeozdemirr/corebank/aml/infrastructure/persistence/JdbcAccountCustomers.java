package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.AccountCustomers;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The aml_account table; the database refuses to change or remove a row (V5__risk_scores.sql). */
@Repository
class JdbcAccountCustomers implements AccountCustomers {

    private final JdbcClient jdbc;

    JdbcAccountCustomers(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean record(AccountId account, CustomerId customer, Instant openedAt, Instant recordedAt) {
        return jdbc.sql("""
                        INSERT INTO aml_account (account_id, customer_id, opened_at, recorded_at)
                        VALUES (:accountId, :customerId, :openedAt, :recordedAt)
                        ON CONFLICT (account_id) DO NOTHING""")
                .param("accountId", account.value())
                .param("customerId", customer.value())
                .param("openedAt", Timestamp.from(openedAt))
                .param("recordedAt", Timestamp.from(recordedAt))
                .update() == 1;
    }
}
