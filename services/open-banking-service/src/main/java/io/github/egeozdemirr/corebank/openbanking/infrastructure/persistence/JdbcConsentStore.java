package io.github.egeozdemirr.corebank.openbanking.infrastructure.persistence;

import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentState;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentConsentChangeException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Consents in three tables: the consent, its scopes and its accounts in the order they were asked for. */
@Repository
class JdbcConsentStore implements ConsentReader, ConsentWriter {

    private final JdbcClient jdbc;

    JdbcConsentStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(Consent consent) {
        ConsentRequest request = consent.request();
        jdbc.sql("""
                        INSERT INTO consent (id, customer_id, tpp_client_id, status, valid_until, received_at,
                                             authorisation_deadline, status_changed_at, version)
                        VALUES (:id, :customerId, :tppClientId, :status, :validUntil, :receivedAt,
                                :authorisationDeadline, :statusChangedAt, :version)
                        """)
                .param("id", consent.id().value())
                .param("customerId", request.customerId().value())
                .param("tppClientId", request.tppClientId().value())
                .param("status", consent.status().name())
                .param("validUntil", Timestamp.from(request.validUntil()))
                .param("receivedAt", Timestamp.from(consent.receivedAt()))
                .param("authorisationDeadline", Timestamp.from(consent.authorisationDeadline()))
                .param("statusChangedAt", Timestamp.from(consent.statusChangedAt()))
                .param("version", consent.version())
                .update();
        for (ConsentScope scope : request.scopes()) {
            jdbc.sql("INSERT INTO consent_scope (consent_id, scope) VALUES (:id, :scope)")
                    .param("id", consent.id().value())
                    .param("scope", scope.name())
                    .update();
        }
        List<AccountId> accounts = request.accounts().ids();
        for (int position = 0; position < accounts.size(); position++) {
            jdbc.sql("INSERT INTO consent_account (consent_id, position, account_id) VALUES (:id, :position, :account)")
                    .param("id", consent.id().value())
                    .param("position", position)
                    .param("account", accounts.get(position).value())
                    .update();
        }
    }

    /** Only the state changes after receipt; what was consented to never does. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void update(Consent consent) {
        int updated = jdbc.sql("""
                        UPDATE consent SET status = :status, status_changed_at = :statusChangedAt, version = version + 1
                         WHERE id = :id AND version = :version
                        """)
                .param("status", consent.status().name())
                .param("statusChangedAt", Timestamp.from(consent.statusChangedAt()))
                .param("id", consent.id().value())
                .param("version", consent.version())
                .update();
        if (updated == 0) {
            throw new ConcurrentConsentChangeException(consent.id());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Consent> findById(ConsentId id) {
        return jdbc.sql("SELECT * FROM consent WHERE id = :id")
                .param("id", id.value())
                .query((row, rowNumber) -> restore(row))
                .optional();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Consent> findByCustomer(CustomerId customer) {
        return jdbc.sql("""
                        SELECT * FROM consent WHERE customer_id = :customerId
                         ORDER BY received_at DESC, id DESC LIMIT :limit
                        """)
                .param("customerId", customer.value())
                .param("limit", MAX_LISTED)
                .query((row, rowNumber) -> restore(row))
                .list();
    }

    /** Each status has its own deadline column and partial index; the two index scans are merged by deadline. */
    @Override
    @Transactional(readOnly = true)
    public List<ConsentId> findDueToExpire(Instant now, int limit) {
        return jdbc.sql("""
                        SELECT id FROM (
                            SELECT id, authorisation_deadline AS due FROM consent
                             WHERE status = 'RECEIVED' AND authorisation_deadline <= :now
                            UNION ALL
                            SELECT id, valid_until AS due FROM consent
                             WHERE status = 'AUTHORISED' AND valid_until <= :now
                        ) AS due_consent
                         ORDER BY due, id LIMIT :limit
                        """)
                .param("now", Timestamp.from(now))
                .param("limit", limit)
                .query((row, rowNumber) -> new ConsentId(row.getObject("id", UUID.class)))
                .list();
    }

    private Consent restore(ResultSet row) throws SQLException {
        ConsentId id = new ConsentId(row.getObject("id", UUID.class));
        ConsentRequest request = ConsentRequest.of(new CustomerId(row.getObject("customer_id", UUID.class)),
                new TppClientId(row.getString("tpp_client_id")), scopesOf(id), accountsOf(id),
                instant(row, "valid_until"));
        return Consent.restore(id, request, instant(row, "received_at"), instant(row, "authorisation_deadline"),
                new ConsentState(ConsentStatus.valueOf(row.getString("status")), instant(row, "status_changed_at"),
                        row.getLong("version")));
    }

    private Set<ConsentScope> scopesOf(ConsentId id) {
        List<ConsentScope> scopes = jdbc.sql("SELECT scope FROM consent_scope WHERE consent_id = :id")
                .param("id", id.value())
                .query((row, rowNumber) -> ConsentScope.valueOf(row.getString("scope")))
                .list();
        return scopes.isEmpty() ? Set.of() : EnumSet.copyOf(scopes);
    }

    private List<AccountId> accountsOf(ConsentId id) {
        return jdbc.sql("SELECT account_id FROM consent_account WHERE consent_id = :id ORDER BY position")
                .param("id", id.value())
                .query((row, rowNumber) -> new AccountId(row.getObject("account_id", UUID.class)))
                .list();
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getTimestamp(column).toInstant();
    }
}
