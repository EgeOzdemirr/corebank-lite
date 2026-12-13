package io.github.egeozdemirr.corebank.openbanking.infrastructure.persistence;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentPaymentChangeException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Creditor;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CreditorIban;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CreditorName;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CustomerUserId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentAmount;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentIdempotencyKey;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentProgress;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentState;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import io.github.egeozdemirr.corebank.openbanking.infrastructure.crypto.ProtectedColumn;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Payments in one table. The payee's IBAN and name are stored only as ciphertext bound to their column and the
 * payment's id (ADR-0014), and set to NULL when the payment is final; the table's checks refuse anything else.
 */
@Repository
class JdbcPaymentStore implements PaymentReader, PaymentWriter {

    private final JdbcClient jdbc;
    private final FieldCipher cipher;

    JdbcPaymentStore(JdbcClient jdbc, FieldCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    /** ON CONFLICT DO NOTHING: a concurrent request with the same key does not abort this transaction. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean addUnlessKeyUsed(Payment payment) {
        PaymentRequest request = payment.request();
        Creditor creditor = payment.progress().creditor()
                .orElseThrow(() -> new IllegalArgumentException("A received payment has its payee"));
        UUID id = payment.id().value();
        int inserted = jdbc.sql("""
                        INSERT INTO payment (id, tpp_client_id, idempotency_key, consent_id, customer_id,
                                             debtor_account_id, amount, currency, creditor_iban, creditor_name, status,
                                             received_at, authorisation_deadline, status_changed_at, version)
                        VALUES (:id, :tppClientId, :idempotencyKey, :consentId, :customerId, :debtorAccountId,
                                :amount, :currency, :creditorIban, :creditorName, :status, :receivedAt,
                                :authorisationDeadline, :statusChangedAt, :version)
                        ON CONFLICT ON CONSTRAINT payment_idempotency_key_uk DO NOTHING
                        """)
                .param("id", id)
                .param("tppClientId", request.tppClientId().value())
                .param("idempotencyKey", request.idempotencyKey().value())
                .param("consentId", request.consentId().value())
                .param("customerId", request.customerId().value())
                .param("debtorAccountId", request.debtorAccountId().value())
                .param("amount", request.amount().value())
                .param("currency", request.amount().currency().getCurrencyCode())
                .param("creditorIban", cipher.encrypt(creditor.iban().value(), ProtectedColumn.PAYMENT_CREDITOR_IBAN,
                        id))
                .param("creditorName", cipher.encrypt(creditor.name().value(), ProtectedColumn.PAYMENT_CREDITOR_NAME,
                        id))
                .param("status", payment.status().name())
                .param("receivedAt", Timestamp.from(payment.receivedAt()))
                .param("authorisationDeadline", Timestamp.from(payment.authorisationDeadline()))
                .param("statusChangedAt", Timestamp.from(payment.statusChangedAt()))
                .param("version", payment.version())
                .update();
        return inserted == 1;
    }

    /** What was asked for never changes; the state does, and the payee is erased once the payment is final. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void update(Payment payment) {
        boolean erasePayee = payment.progress().creditor().isEmpty();
        int updated = jdbc.sql("""
                        UPDATE payment SET status = :status, status_changed_at = :statusChangedAt,
                                           authorised_by = :authorisedBy, transfer_id = :transferId,
                                           failure_reason = :failureReason,
                                           creditor_iban = CASE WHEN :erasePayee THEN NULL ELSE creditor_iban END,
                                           creditor_name = CASE WHEN :erasePayee THEN NULL ELSE creditor_name END,
                                           version = version + 1
                         WHERE id = :id AND version = :version
                        """)
                .param("status", payment.status().name())
                .param("statusChangedAt", Timestamp.from(payment.statusChangedAt()))
                .param("authorisedBy", payment.progress().authorisedBy().map(CustomerUserId::value).orElse(null))
                .param("transferId", payment.progress().transferId().map(TransferId::value).orElse(null))
                .param("failureReason", payment.progress().failureReason().map(FailureReason::code).orElse(null))
                .param("erasePayee", erasePayee)
                .param("id", payment.id().value())
                .param("version", payment.version())
                .update();
        if (updated == 0) {
            throw new ConcurrentPaymentChangeException(payment.id());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Payment> findById(PaymentId id) {
        return jdbc.sql("SELECT * FROM payment WHERE id = :id")
                .param("id", id.value())
                .query((row, rowNumber) -> restore(row))
                .optional();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Payment> findByIdempotencyKey(TppClientId tpp, PaymentIdempotencyKey key) {
        return jdbc.sql("SELECT * FROM payment WHERE tpp_client_id = :tppClientId AND idempotency_key = :key")
                .param("tppClientId", tpp.value())
                .param("key", key.value())
                .query((row, rowNumber) -> restore(row))
                .optional();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Payment> findByCustomer(CustomerId customer) {
        return jdbc.sql("""
                        SELECT * FROM payment WHERE customer_id = :customerId
                         ORDER BY received_at DESC, id DESC LIMIT :limit
                        """)
                .param("customerId", customer.value())
                .param("limit", MAX_LISTED)
                .query((row, rowNumber) -> restore(row))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentId> findDueToExpire(Instant now, int limit) {
        return jdbc.sql("""
                        SELECT id FROM payment WHERE status = 'RECEIVED' AND authorisation_deadline <= :now
                         ORDER BY authorisation_deadline, id LIMIT :limit
                        """)
                .param("now", Timestamp.from(now))
                .param("limit", limit)
                .query((row, rowNumber) -> new PaymentId(row.getObject("id", UUID.class)))
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentId> findAwaitingTransfer(Instant changedBefore, int limit) {
        return jdbc.sql("""
                        SELECT id FROM payment WHERE status = 'AUTHORISING' AND status_changed_at <= :changedBefore
                         ORDER BY status_changed_at, id LIMIT :limit
                        """)
                .param("changedBefore", Timestamp.from(changedBefore))
                .param("limit", limit)
                .query((row, rowNumber) -> new PaymentId(row.getObject("id", UUID.class)))
                .list();
    }

    private Payment restore(ResultSet row) throws SQLException {
        PaymentId id = new PaymentId(row.getObject("id", UUID.class));
        PaymentRequest request = new PaymentRequest(new TppClientId(row.getString("tpp_client_id")),
                new PaymentIdempotencyKey(row.getString("idempotency_key")),
                new ConsentId(row.getObject("consent_id", UUID.class)),
                new CustomerId(row.getObject("customer_id", UUID.class)),
                new AccountId(row.getObject("debtor_account_id", UUID.class)),
                new PaymentAmount(row.getBigDecimal("amount"), Currency.getInstance(row.getString("currency"))));
        PaymentProgress progress = new PaymentProgress(creditorOf(row, id),
                nullable(row.getString("authorised_by"), CustomerUserId::new),
                nullable(row.getObject("transfer_id", UUID.class), TransferId::new),
                nullable(row.getString("failure_reason"), FailureReason::new));
        return Payment.restore(id, request, instant(row, "received_at"), instant(row, "authorisation_deadline"),
                new PaymentState(PaymentStatus.valueOf(row.getString("status")), instant(row, "status_changed_at"),
                        row.getLong("version")), progress);
    }

    /** Null once erased: the payment is final. */
    private Creditor creditorOf(ResultSet row, PaymentId id) throws SQLException {
        byte[] iban = row.getBytes("creditor_iban");
        byte[] name = row.getBytes("creditor_name");
        if (iban == null || name == null) {
            return null;
        }
        return new Creditor(
                new CreditorIban(cipher.decrypt(iban, ProtectedColumn.PAYMENT_CREDITOR_IBAN, id.value())),
                new CreditorName(cipher.decrypt(name, ProtectedColumn.PAYMENT_CREDITOR_NAME, id.value())));
    }

    private static <S, T> T nullable(S stored, Function<S, T> type) {
        return stored == null ? null : type.apply(stored);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getTimestamp(column).toInstant();
    }
}
