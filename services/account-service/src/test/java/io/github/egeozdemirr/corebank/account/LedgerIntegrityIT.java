package io.github.egeozdemirr.corebank.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.account.infrastructure.crypto.BlindIndex;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.account.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** The database enforces the ledger rules on its own, even if application code is bypassed. */
@SpringBootTest
@Import(PostgresContainerConfiguration.class)
class LedgerIntegrityIT {

    private static final UUID TRY_FUNDING = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID USD_FUNDING = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID EUR_FUNDING = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private static final String CUSTOMER_IBAN = "TR159999900000000000009998";
    private static final String CUSTOMER_NAME = "Zeynep Arslan";
    private static final String CUSTOMER_TCKN = "10000000146";

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private FieldCipher cipher;

    @Autowired
    private BlindIndex tcknIndex;

    @Test
    void flyway_seedsOneFundingAccountPerSupportedCurrency() {
        assertThat(jdbcClient.sql("SELECT currency FROM account WHERE account_type = 'FUNDING' ORDER BY currency")
                .query(String.class).list()).containsExactly("EUR", "TRY", "USD");
    }

    @Test
    void balancedPosting_isAccepted() {
        UUID postingId = UUID.randomUUID();

        transactionTemplate.executeWithoutResult(status -> {
            insertHeader(postingId);
            insertEntry(postingId, TRY_FUNDING, "DEBIT", "5.00", "TRY");
            insertEntry(postingId, USD_FUNDING, "CREDIT", "5.00", "TRY");
        });

        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM ledger_entry WHERE posting_id = :id")
                .param("id", postingId).query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void unbalancedPosting_isRejectedAtCommit() {
        UUID postingId = UUID.randomUUID();

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            insertHeader(postingId);
            insertEntry(postingId, TRY_FUNDING, "DEBIT", "10.00", "TRY");
            insertEntry(postingId, USD_FUNDING, "CREDIT", "9.99", "TRY");
        })).isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("does not balance");
    }

    @Test
    void postingMixingCurrencies_isRejectedAtCommit() {
        UUID postingId = UUID.randomUUID();

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            insertHeader(postingId);
            insertEntry(postingId, TRY_FUNDING, "DEBIT", "10.00", "TRY");
            insertEntry(postingId, EUR_FUNDING, "CREDIT", "10.00", "EUR");
        })).isInstanceOf(DataAccessException.class).rootCause().hasMessageContaining("does not balance");
    }

    @Test
    void ledgerEntries_cannotBeUpdatedOrDeleted() {
        UUID postingId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            insertHeader(postingId);
            insertEntry(postingId, TRY_FUNDING, "DEBIT", "1.00", "TRY");
            insertEntry(postingId, USD_FUNDING, "CREDIT", "1.00", "TRY");
        });

        assertThatThrownBy(() -> jdbcClient.sql("UPDATE ledger_entry SET amount = 2 WHERE posting_id = :id")
                .param("id", postingId).update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbcClient.sql("DELETE FROM ledger_entry WHERE posting_id = :id")
                .param("id", postingId).update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
    }

    @Test
    void entryWithoutPostingHeader_isRejected() {
        assertThatThrownBy(() -> insertEntry(UUID.randomUUID(), TRY_FUNDING, "DEBIT", "1.00", "TRY"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("ledger_entry_posting_fk");
    }

    @Test
    void postingHeaderWithoutEntries_isRejectedAtCommit() {
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> insertHeader(UUID.randomUUID())))
                .isInstanceOf(DataAccessException.class).rootCause()
                .hasMessageContaining("fewer than two ledger entries");
    }

    @Test
    void postingHeaders_cannotBeUpdatedDeletedOrTruncated() {
        UUID postingId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            insertHeader(postingId);
            insertEntry(postingId, TRY_FUNDING, "DEBIT", "1.00", "TRY");
            insertEntry(postingId, USD_FUNDING, "CREDIT", "1.00", "TRY");
        });

        assertThatThrownBy(() -> jdbcClient.sql("UPDATE posting SET posted_at = now() WHERE id = :id")
                .param("id", postingId).update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("posting is append-only");
        assertThatThrownBy(() -> jdbcClient.sql("DELETE FROM posting WHERE id = :id").param("id", postingId).update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("posting is append-only");
        assertThatThrownBy(() -> jdbcClient.sql("TRUNCATE posting CASCADE").update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
    }

    /** ADR-0009: only a REVERSAL names an original, never itself, and a posting is reversed at most once. */
    @Test
    void reversalHeaders_nameExactlyOneOriginalAndReverseItOnce() {
        UUID original = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            insertHeader(original);
            insertEntry(original, TRY_FUNDING, "DEBIT", "1.00", "TRY");
            insertEntry(original, USD_FUNDING, "CREDIT", "1.00", "TRY");
        });

        assertThatThrownBy(() -> insertReversalHeader(UUID.randomUUID(), "REVERSAL", null))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("posting_reversal_names_original_ck");
        assertThatThrownBy(() -> insertReversalHeader(UUID.randomUUID(), "TRANSFER", original))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("posting_reversal_names_original_ck");
        UUID selfReversal = UUID.randomUUID();
        assertThatThrownBy(() -> insertReversalHeader(selfReversal, "REVERSAL", selfReversal))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("posting_reversal_names_original_ck");
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            insertReversalHeader(UUID.randomUUID(), "REVERSAL", original);
            insertReversalHeader(UUID.randomUUID(), "REVERSAL", original);
        })).isInstanceOf(DataAccessException.class).hasMessageContaining("posting_reversed_once_uk");
    }

    @Test
    void ledger_cannotBeTruncated() {
        assertThatThrownBy(() -> jdbcClient.sql("TRUNCATE ledger_entry").update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
    }

    @Test
    void ledger_cannotBeTruncatedThroughCascadeFromAccount() {
        assertThatThrownBy(() -> jdbcClient.sql("TRUNCATE account CASCADE").update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
    }

    @Test
    void customerAccount_cannotHaveNegativeBalanceEvenViaSql() {
        assertThatThrownBy(() -> insertCustomerAccount(UUID.randomUUID(), "TR809999900000000000000999", "-1"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("account_owner_matches_type_ck");
    }

    @Test
    void customerAccount_cannotLackItsTcknEvenViaSql() {
        UUID accountId = UUID.randomUUID();
        assertThatThrownBy(() -> jdbcClient.sql("""
                        INSERT INTO account (id, iban, account_type, customer_id, holder_name_ciphertext, currency,
                                             balance, status, opened_at, version)
                        VALUES (:id, 'TR809999900000000000000999', 'CUSTOMER', :customer, :holder, 'TRY', 0,
                                'ACTIVE', now(), 0)
                        """)
                .param("id", accountId)
                .param("customer", UUID.randomUUID())
                .param("holder", cipher.encrypt(CUSTOMER_NAME, ProtectedColumn.ACCOUNT_HOLDER_NAME, accountId))
                .update())
                .isInstanceOf(DataAccessException.class).hasMessageContaining("account_owner_matches_type_ck");
    }

    /**
     * PostgreSQL copies the whole failing row into a constraint error ("Failing row contains ..."); the account row
     * holds the IBAN in plaintext (the holder's name and TCKN only encrypted, ADR-0014), and the error ends up in
     * logged stack traces (KVKK).
     */
    @Test
    void constraintViolation_doesNotCarryTheAccountRowIntoTheException() {
        UUID accountId = UUID.randomUUID();
        insertCustomerAccount(accountId, CUSTOMER_IBAN, "0");

        assertThatThrownBy(() -> jdbcClient.sql("UPDATE account SET balance = -1 WHERE id = :id")
                .param("id", accountId).update())
                .satisfies(violation -> assertThat(fullText(violation))
                        .contains("account_owner_matches_type_ck")
                        .doesNotContain(CUSTOMER_TCKN, CUSTOMER_NAME, CUSTOMER_IBAN));
    }

    private void insertCustomerAccount(UUID accountId, String iban, String balance) {
        jdbcClient.sql("""
                        INSERT INTO account (id, iban, account_type, customer_id, holder_name_ciphertext,
                                             holder_tckn_ciphertext, holder_tckn_index, currency, balance, status,
                                             opened_at, version)
                        VALUES (:id, :iban, 'CUSTOMER', :customer, :holder, :tckn, :tcknIndex, 'TRY',
                                CAST(:balance AS NUMERIC), 'ACTIVE', now(), 0)
                        """)
                .param("id", accountId)
                .param("iban", iban)
                .param("customer", UUID.randomUUID())
                .param("holder", cipher.encrypt(CUSTOMER_NAME, ProtectedColumn.ACCOUNT_HOLDER_NAME, accountId))
                .param("tckn", cipher.encrypt(CUSTOMER_TCKN, ProtectedColumn.ACCOUNT_HOLDER_TCKN, accountId))
                .param("tcknIndex", tcknIndex.of(CUSTOMER_TCKN))
                .param("balance", balance)
                .update();
    }

    private static String fullText(Throwable throwable) {
        StringBuilder text = new StringBuilder();
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            text.append(cause).append('\n');
        }
        return text.toString();
    }

    private void insertHeader(UUID postingId) {
        jdbcClient.sql("INSERT INTO posting (id, posting_type, posted_at) VALUES (:id, 'OPENING_DEPOSIT', :postedAt)")
                .param("id", postingId)
                .param("postedAt", Timestamp.from(Instant.now()))
                .update();
    }

    private void insertReversalHeader(UUID postingId, String postingType, UUID reverses) {
        jdbcClient.sql("""
                        INSERT INTO posting (id, posting_type, posted_at, reverses_posting_id)
                        VALUES (:id, :type, :postedAt, :reverses)
                        """)
                .param("id", postingId)
                .param("type", postingType)
                .param("postedAt", Timestamp.from(Instant.now()))
                .param("reverses", reverses, Types.OTHER)
                .update();
    }

    private void insertEntry(UUID postingId, UUID accountId, String direction, String amount, String currency) {
        jdbcClient.sql("""
                        INSERT INTO ledger_entry (id, posting_id, account_id, direction, amount, currency,
                                                  posting_type, posted_at)
                        VALUES (:id, :posting, :account, :direction, CAST(:amount AS NUMERIC), :currency,
                                'OPENING_DEPOSIT', :postedAt)
                        """)
                .param("id", UUID.randomUUID())
                .param("posting", postingId)
                .param("account", accountId)
                .param("direction", direction)
                .param("amount", amount)
                .param("currency", currency)
                .param("postedAt", Timestamp.from(Instant.now()))
                .update();
    }
}
