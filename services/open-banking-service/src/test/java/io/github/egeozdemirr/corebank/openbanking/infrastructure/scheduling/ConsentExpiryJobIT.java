package io.github.egeozdemirr.corebank.openbanking.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentStatus;
import io.github.egeozdemirr.corebank.openbanking.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.PostgresContainerConfiguration;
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
 * The expiry job against real PostgreSQL: under its ShedLock lock it closes the consents whose time is up, writes
 * each ConsentClosed to the outbox as {@code system:consent-expiry}, and records its run for the stale-job alarm.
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
    void run_takesTheClusterLock_andIsMonitored() {
        job.expireDueConsents();

        assertThat(jdbc.sql("SELECT count(*) FROM shedlock WHERE name = 'consent-expiry'").query(Long.class).single())
                .isEqualTo(1);
        assertThat(meters.get("corebank.jobs.last.success").tag("task", "consent-expiry").gauge().value())
                .as("a successful run is recorded for the stale-job alarm").isPositive();
    }

    private long outboxRows(UUID consentId) {
        return jdbc.sql("SELECT count(*) FROM outbox_event WHERE aggregate_id = :id")
                .param("id", consentId).query(Long.class).single();
    }

    private Consent stored(Consent consent) {
        transactions.executeWithoutResult(status -> writer.add(consent));
        return consent;
    }
}
