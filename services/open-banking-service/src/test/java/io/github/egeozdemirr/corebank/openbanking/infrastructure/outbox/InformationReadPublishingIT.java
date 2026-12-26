package io.github.egeozdemirr.corebank.openbanking.infrastructure.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.openbanking.application.InformationRead;
import io.github.egeozdemirr.corebank.openbanking.application.InformationReadRecorder;
import io.github.egeozdemirr.corebank.openbanking.application.InformationResource;
import io.github.egeozdemirr.corebank.openbanking.application.port.InformationReadPublisher;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.openbanking.support.TestConsents;
import io.github.egeozdemirr.corebank.openbanking.support.TopicReader;
import io.github.egeozdemirr.corebank.outbox.OutboxRelay;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.IllegalTransactionStateException;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Account information reads through the outbox to Kafka (ADR-0026): valid contracts keyed by the consent, with the
 * third party as actor and identifiers only.
 */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class InformationReadPublishingIT {

    private static final String CORRELATION_ID = "correlation-read-1";

    @Autowired
    private InformationReadRecorder recorder;

    @Autowired
    private InformationReadPublisher publisher;

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private KafkaContainer kafkaContainer;

    private final ConsentId consent = new ConsentId(UUID.randomUUID());
    private final AccountId account = new AccountId(UUID.randomUUID());

    @BeforeEach
    void actInARequest() {
        MDC.put("correlationId", CORRELATION_ID);
    }

    @AfterEach
    void leaveTheRequest() {
        MDC.clear();
    }

    @Test
    void servedRead_reachesItsTopicAsAValidContractKeyedByTheConsent() {
        CustomerId customer = new CustomerId(UUID.randomUUID());

        recorder.record(new InformationRead(TestConsents.TPP, consent, Optional.of(customer),
                InformationResource.BALANCE, List.of(account)), InformationRead.SERVED);

        JsonNode event = published();
        assertThat(event.get("eventType").asString()).isEqualTo("AccountInformationRead");
        assertThat(event.get("actorUserId").asString()).isEqualTo(TestConsents.TPP.value());
        assertThat(event.get("correlationId").asString()).isEqualTo(CORRELATION_ID);
        JsonNode payload = event.get("payload");
        assertThat(payload.get("consentId").asString()).isEqualTo(consent.toString());
        assertThat(payload.get("customerId").asString()).isEqualTo(customer.toString());
        assertThat(payload.get("resource").asString()).isEqualTo("BALANCE");
        assertThat(payload.get("accountIds").values()).extracting(JsonNode::asString)
                .containsExactly(account.toString());
        assertThat(payload.get("outcome").asString()).isEqualTo("SERVED");
    }

    /** The third party has no such consent, so the event names no customer, and says so with a null. */
    @Test
    void readUnderAnUnknownConsent_isPublishedWithoutACustomer() {
        recorder.record(new InformationRead(TestConsents.TPP, consent, Optional.empty(), InformationResource.ACCOUNTS,
                List.of()), "CONSENT_NOT_FOUND");

        JsonNode payload = published().get("payload");
        assertThat(payload.get("customerId").isNull()).isTrue();
        assertThat(payload.get("accountIds").isEmpty()).isTrue();
        assertThat(payload.get("outcome").asString()).isEqualTo("CONSENT_NOT_FOUND");
    }

    @Test
    void publishing_needsTheRecordersTransaction() {
        InformationRead read = new InformationRead(TestConsents.TPP, consent, Optional.empty(),
                InformationResource.ACCOUNTS, List.of());
        Instant now = Instant.now();

        assertThatThrownBy(() -> publisher.publish(read, "CONSENT_NOT_FOUND", now))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private JsonNode published() {
        relay.relayBacklog();
        ConsumerRecord<String, String> message = new TopicReader(kafkaContainer.getBootstrapServers())
                .readKey(EventCatalog.ACCOUNT_INFORMATION_READ_V1.topic(), consent.toString());
        assertThat(new ContractSchemaValidator().validate(EventCatalog.ACCOUNT_INFORMATION_READ_V1, message.value()))
                .isEmpty();
        return jsonMapper.readTree(message.value());
    }
}
