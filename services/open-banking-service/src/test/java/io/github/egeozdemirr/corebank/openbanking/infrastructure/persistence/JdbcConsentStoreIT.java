package io.github.egeozdemirr.corebank.openbanking.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConcurrentConsentChangeException;
import io.github.egeozdemirr.corebank.openbanking.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.TestConsents;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** Consents against real PostgreSQL: stored and read back whole, updated only from the version they were read at. */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class JdbcConsentStoreIT {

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

    @Test
    void rules_comeFromConfiguration() {
        assertThat(rules).isEqualTo(new ConsentRules(Duration.ofMinutes(15), Duration.ofDays(90)));
    }

    @Test
    void receivedConsent_readsBackWithEverythingItWasGiven() {
        Consent consent = TestConsents.received(rules, clock.instant());

        transactions.executeWithoutResult(status -> writer.add(consent));

        Consent stored = reader.findById(consent.id()).orElseThrow();
        assertThat(stored.request()).isEqualTo(consent.request());
        assertThat(stored.request().accounts().ids())
                .containsExactlyElementsOf(consent.request().accounts().ids());
        assertThat(stored.status()).isEqualTo(ConsentStatus.RECEIVED);
        assertThat(stored.receivedAt()).isEqualTo(consent.receivedAt());
        assertThat(stored.authorisationDeadline()).isEqualTo(consent.authorisationDeadline());
        assertThat(stored.statusChangedAt()).isEqualTo(consent.statusChangedAt());
        assertThat(stored.version()).isZero();
    }

    @Test
    void authorisedConsent_isStoredWithItsNewStateAndVersion() {
        Consent consent = stored();
        Consent read = reader.findById(consent.id()).orElseThrow();
        Instant answeredAt = read.receivedAt().plusSeconds(60);
        read.authorise(answeredAt);

        transactions.executeWithoutResult(status -> writer.update(read));

        Consent stored = reader.findById(consent.id()).orElseThrow();
        assertThat(stored.status()).isEqualTo(ConsentStatus.AUTHORISED);
        assertThat(stored.statusChangedAt()).isEqualTo(answeredAt);
        assertThat(stored.version()).isEqualTo(1);
    }

    /** Two answers read at the same version: the second must not overwrite the first. */
    @Test
    void update_fromAnOutdatedVersion_isRefused() {
        Consent consent = stored();
        Consent authorising = reader.findById(consent.id()).orElseThrow();
        Consent rejecting = reader.findById(consent.id()).orElseThrow();
        authorising.authorise(consent.receivedAt().plusSeconds(1));
        rejecting.reject(consent.receivedAt().plusSeconds(1));
        transactions.executeWithoutResult(status -> writer.update(authorising));

        assertThatThrownBy(() -> transactions.executeWithoutResult(status -> writer.update(rejecting)))
                .isInstanceOf(ConcurrentConsentChangeException.class);
        assertThat(reader.findById(consent.id()).orElseThrow().status()).isEqualTo(ConsentStatus.AUTHORISED);
    }

    @Test
    void writes_needTheCallersTransaction() {
        Consent consent = TestConsents.received(rules, clock.instant());

        assertThatThrownBy(() -> writer.add(consent)).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void unknownConsent_isEmpty() {
        assertThat(reader.findById(new ConsentId(UUID.randomUUID()))).isEmpty();
    }

    @Test
    void database_refusesAStatusTheDomainDoesNotKnow() {
        Consent consent = stored();

        assertThatThrownBy(() -> jdbc.sql("UPDATE consent SET status = 'SUSPENDED' WHERE id = :id")
                .param("id", consent.id().value()).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private Consent stored() {
        Consent consent = TestConsents.received(rules, clock.instant());
        transactions.executeWithoutResult(status -> writer.add(consent));
        return consent;
    }
}
