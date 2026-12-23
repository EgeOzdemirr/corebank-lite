package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.AccountHolders;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.AccountHolder;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ScreeningBasis;
import io.github.egeozdemirr.corebank.aml.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The account holders to screen again (V8__screened_parties.sql), each name encrypted and bound to its account. */
@Repository
class JdbcAccountHolders implements AccountHolders {

    private static final String ADD = """
            INSERT INTO screened_party (account_id, opening_event_id, currency, holder_name, recorded_at)
            VALUES (:accountId, :opening, :currency, :holderName, :recordedAt)
            ON CONFLICT (account_id) DO NOTHING""";
    private static final String NOT_SCREENED = """
            SELECT account_id, opening_event_id, currency, holder_name FROM screened_party
             WHERE recorded_at < :recordedBefore AND screened_with IS DISTINCT FROM :basis
             ORDER BY recorded_at, account_id
             LIMIT :limit""";
    private static final String MARK = """
            UPDATE screened_party SET screened_with = :basis, screened_at = :screenedAt
             WHERE account_id IN (:accounts)""";

    private final JdbcClient jdbc;
    private final FieldCipher cipher;

    JdbcAccountHolders(JdbcClient jdbc, FieldCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public boolean addIfAbsent(AccountHolder holder, Instant recordedAt) {
        UUID account = holder.account().value();
        return jdbc.sql(ADD)
                .param("accountId", account)
                .param("opening", holder.opening().value())
                .param("currency", holder.currency().getCurrencyCode())
                .param("holderName", cipher.encrypt(holder.name().value(), ProtectedColumn.SCREENED_HOLDER_NAME,
                        account))
                .param("recordedAt", Timestamp.from(recordedAt))
                .update() == 1;
    }

    @Override
    public List<AccountHolder> notScreenedWith(ScreeningBasis basis, Instant recordedBefore, int limit) {
        return jdbc.sql(NOT_SCREENED)
                .param("recordedBefore", Timestamp.from(recordedBefore))
                .param("basis", basis.value())
                .param("limit", limit)
                .query((row, number) -> read(row)).list();
    }

    @Override
    public void markScreened(List<AccountHolder> holders, ScreeningBasis basis, Instant screenedAt) {
        if (holders.isEmpty()) {
            return;
        }
        jdbc.sql(MARK)
                .param("basis", basis.value())
                .param("screenedAt", Timestamp.from(screenedAt))
                .param("accounts", holders.stream().map(holder -> holder.account().value()).toList())
                .update();
    }

    private AccountHolder read(ResultSet row) throws SQLException {
        UUID account = row.getObject("account_id", UUID.class);
        return new AccountHolder(new AccountId(account),
                new EventId(row.getObject("opening_event_id", UUID.class)),
                Currency.getInstance(row.getString("currency")), new PartyName(cipher.decrypt(
                        row.getBytes("holder_name"), ProtectedColumn.SCREENED_HOLDER_NAME, account)));
    }
}
