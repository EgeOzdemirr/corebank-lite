package io.github.egeozdemirr.corebank.openbanking.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.crypto.FieldProtectionException;
import io.github.egeozdemirr.corebank.openbanking.application.PaymentRules;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentWriter;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentPaymentChangeException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CustomerUserId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import io.github.egeozdemirr.corebank.openbanking.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.StoredPayments;
import io.github.egeozdemirr.corebank.openbanking.support.TestPayments;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Payments against real PostgreSQL (ADR-0026, ADR-0014): the payee only as ciphertext bound to its row, erased once
 * the payment is final, and the table's checks refusing anything else.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class JdbcPaymentStoreIT {

    private static final CustomerUserId LOGIN = new CustomerUserId("customer-login");

    @Autowired
    private PaymentReader reader;

    @Autowired
    private PaymentWriter writer;

    @Autowired
    private ConsentWriter consents;

    @Autowired
    private ConsentRules consentRules;

    @Autowired
    private PaymentRules paymentRules;

    @Autowired
    private Clock clock;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private JdbcClient jdbc;

    private StoredPayments stored;

    @BeforeEach
    void storeThroughThePorts() {
        stored = new StoredPayments(consents, writer, consentRules, transactions);
    }

    @Test
    void rules_comeFromConfiguration() {
        assertThat(paymentRules).isEqualTo(new PaymentRules(Duration.ofMinutes(15), Duration.ofMinutes(1)));
    }

    @Test
    void receivedPayment_readsBackWithEverything_whileThePayeeIsStoredOnlyEncrypted() {
        Payment payment = stored.received(clock.instant());

        Payment read = reader.findById(payment.id()).orElseThrow();
        assertThat(read.request()).isEqualTo(payment.request());
        assertThat(read.progress().creditor()).isEqualTo(payment.progress().creditor());
        assertThat(read.status()).isEqualTo(PaymentStatus.RECEIVED);
        assertThat(read.receivedAt()).isEqualTo(payment.receivedAt());
        assertThat(read.authorisationDeadline()).isEqualTo(payment.authorisationDeadline());
        assertThat(read.version()).isZero();
        String storedRow = jdbc.sql("""
                        SELECT encode(creditor_iban, 'escape') || encode(creditor_name, 'escape') FROM payment
                         WHERE id = :id
                        """).param("id", payment.id().value()).query(String.class).single();
        assertThat(storedRow).doesNotContain(payment.progress().creditor().orElseThrow().iban().value())
                .doesNotContain("Sentetik");
    }

    @Test
    void sameKeyOfTheSameThirdParty_isStoredOnce_andFoundByIt() {
        Payment payment = stored.received(clock.instant());
        PaymentRequest request = payment.request();
        Payment sameKey = TestPayments.received(request, clock.instant());
        Payment otherTpp = TestPayments.received(new PaymentRequest(new TppClientId("other-tpp"),
                request.idempotencyKey(), request.consentId(), request.customerId(), request.debtorAccountId(),
                request.amount()), clock.instant());

        Boolean sameKeyAdded = transactions.execute(status -> writer.addUnlessKeyUsed(sameKey));
        Boolean otherTppAdded = transactions.execute(status -> writer.addUnlessKeyUsed(otherTpp));

        assertThat(sameKeyAdded).isFalse();
        assertThat(otherTppAdded).isTrue();
        assertThat(reader.findByIdempotencyKey(request.tppClientId(), request.idempotencyKey()))
                .hasValueSatisfying(found -> assertThat(found.id()).isEqualTo(payment.id()));
    }

    @Test
    void finalPayment_isStoredWithoutItsPayee() {
        Payment payment = reader.findById(stored.received(clock.instant()).id()).orElseThrow();
        payment.startAuthorisation(LOGIN, payment.receivedAt().plusSeconds(1));
        stored.update(payment);
        Payment authorising = reader.findById(payment.id()).orElseThrow();
        assertThat(authorising.progress().creditor()).as("kept while transfer-service may be asked").isPresent();
        assertThat(authorising.progress().authorisedBy()).contains(LOGIN);

        TransferId transfer = new TransferId(UUID.randomUUID());
        authorising.complete(transfer, payment.receivedAt().plusSeconds(2));
        stored.update(authorising);

        Payment authorised = reader.findById(payment.id()).orElseThrow();
        assertThat(authorised.status()).isEqualTo(PaymentStatus.AUTHORISED);
        assertThat(authorised.progress().transferId()).contains(transfer);
        assertThat(authorised.progress().creditor()).isEmpty();
        assertThat(authorised.version()).isEqualTo(2);
        assertThat(payeeColumnsAreNull(payment)).isTrue();
    }

    @Test
    void failedPayment_keepsTransferServicesCode_withoutThePayee() {
        Payment payment = reader.findById(stored.received(clock.instant()).id()).orElseThrow();
        payment.startAuthorisation(LOGIN, payment.receivedAt());
        stored.update(payment);
        Payment authorising = reader.findById(payment.id()).orElseThrow();
        authorising.fail(new FailureReason("DAILY_LIMIT_EXCEEDED"), payment.receivedAt().plusSeconds(1));
        stored.update(authorising);

        assertThat(reader.findById(payment.id()).orElseThrow().progress().failureReason())
                .contains(new FailureReason("DAILY_LIMIT_EXCEEDED"));
        assertThat(payeeColumnsAreNull(payment)).isTrue();
    }

    @Test
    void update_fromAnOutdatedVersion_isRefused() {
        Payment payment = stored.received(clock.instant());
        Payment authorising = reader.findById(payment.id()).orElseThrow();
        Payment rejecting = reader.findById(payment.id()).orElseThrow();
        authorising.startAuthorisation(LOGIN, payment.receivedAt());
        rejecting.reject(payment.receivedAt());
        stored.update(authorising);

        assertThatThrownBy(() -> stored.update(rejecting)).isInstanceOf(ConcurrentPaymentChangeException.class);
        assertThat(reader.findById(payment.id()).orElseThrow().status()).isEqualTo(PaymentStatus.AUTHORISING);
    }

    @Test
    void database_refusesAFinalPaymentThatKeepsItsPayee() {
        Payment payment = stored.received(clock.instant());

        assertThatThrownBy(() -> jdbc.sql("UPDATE payment SET status = 'REJECTED' WHERE id = :id")
                .param("id", payment.id().value()).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("UPDATE payment SET creditor_name = NULL WHERE id = :id")
                .param("id", payment.id().value()).update()).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void payee_isBoundToItsPayment() {
        Payment first = stored.received(clock.instant());
        Payment second = stored.received(clock.instant());
        jdbc.sql("""
                        UPDATE payment SET creditor_iban = (SELECT creditor_iban FROM payment WHERE id = :from)
                         WHERE id = :to
                        """).param("from", first.id().value()).param("to", second.id().value()).update();

        assertThatThrownBy(() -> reader.findById(second.id())).isInstanceOf(FieldProtectionException.class);
    }

    @Test
    void job_findsUnansweredPaymentsPastTheirWindow_andAuthorisationsWaitingForTransferService() {
        Instant now = clock.instant();
        Payment overdue = stored.received(now.minus(Duration.ofMinutes(16)));
        Payment waiting = stored.received(now);
        Payment stuck = reader.findById(stored.received(now.minus(Duration.ofMinutes(5))).id()).orElseThrow();
        stuck.startAuthorisation(LOGIN, stuck.receivedAt().plusSeconds(1));
        stored.update(stuck);

        assertThat(reader.findDueToExpire(now, 1000)).contains(overdue.id()).doesNotContain(waiting.id(), stuck.id());
        assertThat(reader.findAwaitingTransfer(now.minus(Duration.ofMinutes(1)), 1000)).contains(stuck.id())
                .doesNotContain(overdue.id(), waiting.id());
        assertThat(reader.findAwaitingTransfer(stuck.statusChangedAt().minusMillis(1), 1000))
                .doesNotContain(stuck.id());
        assertThat(reader.findByCustomer(waiting.request().customerId())).extracting(Payment::id)
                .containsExactly(waiting.id());
    }

    private boolean payeeColumnsAreNull(Payment payment) {
        return jdbc.sql("SELECT creditor_iban IS NULL AND creditor_name IS NULL FROM payment WHERE id = :id")
                .param("id", payment.id().value()).query(Boolean.class).single();
    }
}
