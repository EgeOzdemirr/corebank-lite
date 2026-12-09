package io.github.egeozdemirr.corebank.openbanking.infrastructure.outbox;

import static io.github.egeozdemirr.corebank.openbanking.support.TopicReader.header;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.openbanking.application.Actor;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentEventPublisher;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentGranted;
import io.github.egeozdemirr.corebank.openbanking.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.TestConsents;
import io.github.egeozdemirr.corebank.openbanking.support.TopicReader;
import io.github.egeozdemirr.corebank.outbox.OutboxHeaders;
import io.github.egeozdemirr.corebank.outbox.OutboxRelay;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consent events reach their topics through the outbox library's relay, against real PostgreSQL and Kafka: in the
 * transaction that changed the consent, as valid contracts keyed by the customer, with identifiers only and the actor
 * the use case named.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class ConsentEventPublishingIT {

    private static final Actor ACTOR = Actor.system("consent-expiry");
    private static final String CORRELATION_ID = "correlation-consent-1";

    @Autowired
    private ConsentWriter writer;

    @Autowired
    private ConsentReader reader;

    @Autowired
    private ConsentEventPublisher publisher;

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private ConsentRules rules;

    @Autowired
    private Clock clock;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private KafkaContainer kafkaContainer;

    @BeforeEach
    void actInARequest() {
        MDC.put("correlationId", CORRELATION_ID);
    }

    @AfterEach
    void leaveTheRequest() {
        MDC.clear();
    }

    @Test
    void grantedConsent_reachesItsTopicAsAValidContractKeyedByTheCustomer() {
        ConsentGranted granted = grantInOneTransaction();

        relay.relayBacklog();

        String customer = granted.customerId().toString();
        ConsumerRecord<String, String> message = new TopicReader(kafkaContainer.getBootstrapServers())
                .readKey(EventCatalog.CONSENT_GRANTED_V1.topic(), customer);
        assertThat(new ContractSchemaValidator().validate(EventCatalog.CONSENT_GRANTED_V1, message.value())).isEmpty();
        assertThat(header(message, OutboxHeaders.EVENT_TYPE)).isEqualTo("ConsentGranted");
        assertThat(header(message, OutboxHeaders.SCHEMA_VERSION)).isEqualTo("1");
        JsonNode event = jsonMapper.readTree(message.value());
        assertThat(event.get("eventId").asString()).isEqualTo(header(message, OutboxHeaders.EVENT_ID));
        assertThat(event.get("actorUserId").asString()).isEqualTo(granted.customerId().toString());
        assertThat(event.get("correlationId").asString()).isEqualTo(CORRELATION_ID);
        JsonNode payload = event.get("payload");
        assertThat(payload.get("consentId").asString()).isEqualTo(granted.consentId().toString());
        assertThat(payload.get("customerId").asString()).isEqualTo(customer);
        assertThat(payload.get("tppClientId").asString()).isEqualTo(TestConsents.TPP.value());
        assertThat(payload.get("scopes").values()).extracting(JsonNode::asString)
                .containsExactly("ACCOUNT_INFORMATION", "PAYMENT_INITIATION");
        assertThat(payload.get("accountIds").values()).extracting(JsonNode::asString)
                .containsExactlyElementsOf(granted.accountIds().stream().map(Object::toString).toList());
    }

    @Test
    void closedConsent_reachesItsTopicWithReasonPreviousStatusAndTheSystemActor() {
        ConsentGranted granted = grantInOneTransaction();
        Consent consent = reader.findById(granted.consentId()).orElseThrow();
        ConsentClosed closed = transactions.execute(status -> {
            ConsentClosed event = consent.expire(granted.validUntil());
            writer.update(consent);
            publisher.publish(event, ACTOR);
            return event;
        });

        relay.relayBacklog();

        ConsumerRecord<String, String> message = new TopicReader(kafkaContainer.getBootstrapServers())
                .readKey(EventCatalog.CONSENT_CLOSED_V1.topic(), closed.customerId().toString());
        assertThat(new ContractSchemaValidator().validate(EventCatalog.CONSENT_CLOSED_V1, message.value())).isEmpty();
        assertThat(header(message, OutboxHeaders.EVENT_TYPE)).isEqualTo("ConsentClosed");
        JsonNode event = jsonMapper.readTree(message.value());
        assertThat(event.get("actorUserId").asString()).isEqualTo("system:consent-expiry");
        assertThat(event.get("correlationId").asString()).isEqualTo(CORRELATION_ID);
        JsonNode payload = event.get("payload");
        assertThat(payload.get("consentId").asString()).isEqualTo(closed.consentId().toString());
        assertThat(payload.get("tppClientId").asString()).isEqualTo(TestConsents.TPP.value());
        assertThat(payload.get("reason").asString()).isEqualTo("EXPIRED");
        assertThat(payload.get("previousStatus").asString()).isEqualTo("AUTHORISED");
    }

    /** Identifiers only (ADR-0026): the outbox keeps the message as plain JSON instead of encrypting it. */
    @Test
    void outboxRow_holdsTheMessageAsPlainJson() {
        ConsentGranted granted = grantInOneTransaction();

        byte[] stored = jdbc.sql("SELECT payload_ciphertext FROM outbox_event WHERE aggregate_id = :id")
                .param("id", granted.consentId().value()).query(byte[].class).single();

        assertThat(jsonMapper.readTree(new String(stored, StandardCharsets.UTF_8)).get("payload").get("consentId")
                .asString()).isEqualTo(granted.consentId().toString());
    }

    @Test
    void publishing_needsTheBusinessTransaction() {
        Consent consent = TestConsents.received(rules, clock.instant());
        ConsentGranted granted = consent.authorise(consent.receivedAt());

        assertThatThrownBy(() -> publisher.publish(granted, Actor.customer(granted.customerId())))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private ConsentGranted grantInOneTransaction() {
        Consent consent = TestConsents.received(rules, clock.instant());
        transactions.executeWithoutResult(status -> writer.add(consent));
        return transactions.execute(status -> {
            ConsentGranted granted = consent.authorise(consent.receivedAt().plusSeconds(1));
            writer.update(consent);
            publisher.publish(granted, Actor.customer(granted.customerId()));
            return granted;
        });
    }
}
