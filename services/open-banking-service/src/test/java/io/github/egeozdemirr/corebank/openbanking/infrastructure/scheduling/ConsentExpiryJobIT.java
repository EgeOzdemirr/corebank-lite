package io.github.egeozdemirr.corebank.openbanking.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentWriter;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CustomerUserId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentStatus;
import io.github.egeozdemirr.corebank.openbanking.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.StoredPayments;
import io.github.egeozdemirr.corebank.openbanking.support.TestConsents;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The expiry job against real PostgreSQL: under its ShedLock lock it closes the consents and payments whose time is
 * up, writes each closing to the outbox as {@code system:consent-expiry}, asks transfer-service again about payments
 * whose answer was lost, and records its run for the stale-job alarm.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class ConsentExpiryJobIT {

    @Autowired
    private ConsentExpiryJob job;

    @Autowired
    private ConsentReader reader;

    @Autowired
    private ConsentWriter writer;

    @Autowired
    private ConsentRules rules;

    @Autowired
    private Clock clock;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private PaymentReader payments;

    @Autowired
    private PaymentWriter paymentWriter;

    @Test
    void run_expiresConsentsPastTheirWindow_andPublishesTheirClosing() {
        Consent overdue = stored(TestConsents.received(rules, clock.instant().minus(Duration.ofMinutes(16))));
        Consent waiting = stored(TestConsents.received(rules, clock.instant()));

        job.expireDueConsents();

        assertThat(reader.findById(overdue.id()).orElseThrow().status()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(reader.findById(waiting.id()).orElseThrow().status()).isEqualTo(ConsentStatus.RECEIVED);
        assertThat(outboxRows(overdue.id().value())).isEqualTo(1);
        assertThat(outboxRows(waiting.id().value())).isZero();
        String message = jdbc.sql("""
                        SELECT convert_from(payload_ciphertext, 'UTF8') FROM outbox_event
                         WHERE aggregate_id = :id AND event_type = 'ConsentClosed'
                        """)
                .param("id", overdue.id().value()).query(String.class).single();
        assertThat(message).contains("\"actorUserId\":\"system:consent-expiry\"", "\"reason\":\"EXPIRED\"",
                "\"previousStatus\":\"RECEIVED\"");
    }

    @Test
    void run_expiresPaymentsPastTheirWindow_andErasesTheirPayee() {
        StoredPayments stored = new StoredPayments(writer, paymentWriter, rules, transactions);
        Payment overdue = stored.received(clock.instant().minus(Duration.ofMinutes(16)));
        Payment waiting = stored.received(clock.instant());

        job.expireDueConsents();

        Payment expired = payments.findById(overdue.id()).orElseThrow();
        assertThat(expired.status()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(expired.progress().creditor()).isEmpty();
        assertThat(payments.findById(waiting.id()).orElseThrow().status()).isEqualTo(PaymentStatus.RECEIVED);
        assertThat(outboxRows(overdue.id().value())).isEqualTo(1);
    }

    /** No transfer-service runs here: the answer stays unknown, the payment waits, and the run still succeeds. */
    @Test
    void run_leavesAPaymentWaiting_whileTransferServiceDoesNotAnswer() {
        StoredPayments stored = new StoredPayments(writer, paymentWriter, rules, transactions);
        Payment stuck = payments.findById(stored.received(clock.instant().minus(Duration.ofMinutes(5))).id())
                .orElseThrow();
        stuck.startAuthorisation(new CustomerUserId("customer-login"), stuck.receivedAt().plusSeconds(1));
        stored.update(stuck);

        job.expireDueConsents();

        Payment waiting = payments.findById(stuck.id()).orElseThrow();
        assertThat(waiting.status()).isEqualTo(PaymentStatus.AUTHORISING);
        assertThat(waiting.progress().creditor()).isPresent();
        assertThat(outboxRows(stuck.id().value())).isZero();
        assertThat(meters.get("corebank.jobs.last.success").tag("task", "consent-expiry").gauge().value())
                .isPositive();
    }

    @Test
    void run_takesTheClusterLock_andIsMonitored() {
        job.expireDueConsents();

        assertThat(jdbc.sql("SELECT count(*) FROM shedlock WHERE name = 'consent-expiry'").query(Long.class).single())
                .isEqualTo(1);
        assertThat(meters.get("corebank.jobs.last.success").tag("task", "consent-expiry").gauge().value())
                .as("a successful run is recorded for the stale-job alarm").isPositive();
    }

    private long outboxRows(UUID aggregateId) {
        return jdbc.sql("SELECT count(*) FROM outbox_event WHERE aggregate_id = :id")
                .param("id", aggregateId).query(Long.class).single();
    }

    private Consent stored(Consent consent) {
        transactions.executeWithoutResult(status -> writer.add(consent));
        return consent;
    }
}
