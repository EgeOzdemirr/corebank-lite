package io.github.egeozdemirr.corebank.openbanking.infrastructure.outbox;

import static io.github.egeozdemirr.corebank.openbanking.support.TopicReader.header;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.openbanking.application.Actor;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentWriter;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentEventPublisher;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentReader;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentWriter;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentInitiated;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CustomerUserId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.FailureReason;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Payment;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.TransferId;
import io.github.egeozdemirr.corebank.openbanking.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.StoredPayments;
import io.github.egeozdemirr.corebank.openbanking.support.TestConsents;
import io.github.egeozdemirr.corebank.openbanking.support.TopicReader;
import io.github.egeozdemirr.corebank.outbox.OutboxHeaders;
import io.github.egeozdemirr.corebank.outbox.OutboxRelay;
import java.time.Clock;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Payment events through the outbox to Kafka (ADR-0026): valid contracts keyed by the debtor account, naming who
 * caused them, with identifiers only and never the payee.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class PaymentEventPublishingIT {

    private static final String CORRELATION_ID = "correlation-payment-1";
    private static final CustomerUserId LOGIN = new CustomerUserId("customer-login");

    @Autowired
    private PaymentReader reader;

    @Autowired
    private PaymentWriter writer;

    @Autowired
    private ConsentWriter consents;

    @Autowired
    private PaymentEventPublisher publisher;

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private ConsentRules rules;

    @Autowired
    private Clock clock;

    @Autowired
    private TransactionTemplate transactions;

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
    void initiatedPayment_reachesItsTopicAsAValidContractKeyedByTheDebtorAccount() {
        Payment payment = authorising();
        String payee = payment.progress().creditor().orElseThrow().iban().value();
        TransferId transfer = new TransferId(UUID.randomUUID());
        Actor customer = Actor.customer(payment.request().customerId());
        PaymentInitiated initiated = transactions.execute(status -> {
            PaymentInitiated event = payment.complete(transfer, payment.statusChangedAt().plusSeconds(1));
            writer.update(payment);
            publisher.publish(event, customer);
            return event;
        });

        relay.relayBacklog();

        ConsumerRecord<String, String> message = new TopicReader(kafkaContainer.getBootstrapServers())
                .readKey(EventCatalog.PAYMENT_INITIATED_V1.topic(), debtorOf(payment));
        assertThat(new ContractSchemaValidator().validate(EventCatalog.PAYMENT_INITIATED_V1, message.value()))
                .isEmpty();
        assertThat(header(message, OutboxHeaders.EVENT_TYPE)).isEqualTo("PaymentInitiated");
        assertThat(message.value()).doesNotContain(payee).doesNotContain("Sentetik");
        JsonNode event = jsonMapper.readTree(message.value());
        assertThat(event.get("actorUserId").asString()).isEqualTo(payment.request().customerId().toString());
        assertThat(event.get("correlationId").asString()).isEqualTo(CORRELATION_ID);
        JsonNode body = event.get("payload");
        assertThat(body.get("paymentId").asString()).isEqualTo(initiated.paymentId().toString());
        assertThat(body.get("transferId").asString()).isEqualTo(transfer.toString());
        assertThat(body.get("tppClientId").asString()).isEqualTo(TestConsents.TPP.value());
        assertThat(body.get("consentId").asString()).isEqualTo(payment.request().consentId().toString());
    }

    @Test
    void failedPayment_reachesTheClosedTopicWithTransferServicesCode() {
        Payment payment = authorising();
        Actor job = Actor.system("consent-expiry");
        transactions.executeWithoutResult(status -> {
            PaymentClosed event = payment.fail(new FailureReason("DAILY_LIMIT_EXCEEDED"),
                    payment.statusChangedAt().plusSeconds(1));
            writer.update(payment);
            publisher.publish(event, job);
        });

        relay.relayBacklog();

        ConsumerRecord<String, String> message = new TopicReader(kafkaContainer.getBootstrapServers())
                .readKey(EventCatalog.PAYMENT_CLOSED_V1.topic(), debtorOf(payment));
        assertThat(new ContractSchemaValidator().validate(EventCatalog.PAYMENT_CLOSED_V1, message.value())).isEmpty();
        JsonNode event = jsonMapper.readTree(message.value());
        assertThat(event.get("actorUserId").asString()).isEqualTo("system:consent-expiry");
        JsonNode body = event.get("payload");
        assertThat(body.get("reason").asString()).isEqualTo("FAILED");
        assertThat(body.get("failureReason").asString()).isEqualTo("DAILY_LIMIT_EXCEEDED");
        assertThat(body.get("previousStatus").asString()).isEqualTo("AUTHORISING");
    }

    private Payment authorising() {
        StoredPayments stored = new StoredPayments(consents, writer, rules, transactions);
        Payment payment = reader.findById(stored.received(clock.instant()).id()).orElseThrow();
        payment.startAuthorisation(LOGIN, payment.receivedAt().plusSeconds(1));
        stored.update(payment);
        return reader.findById(payment.id()).orElseThrow();
    }

    private static String debtorOf(Payment payment) {
        return payment.request().debtorAccountId().toString();
    }
}
