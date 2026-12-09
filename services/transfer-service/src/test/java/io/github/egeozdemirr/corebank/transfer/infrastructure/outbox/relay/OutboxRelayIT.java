package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay;

import static io.github.egeozdemirr.corebank.transfer.infrastructure.outbox.relay.TopicReader.header;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.BENEFICIARY_NAME;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NOW;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.POLICY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.SOURCE_IBAN;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.TARGET_IBAN;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.FieldProtectionException;
import io.github.egeozdemirr.corebank.outbox.OutboxHeaders;
import io.github.egeozdemirr.corebank.outbox.OutboxRelay;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferEventPublisher;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferEvent;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.json.JsonMapper;

/**
 * This service's events through the outbox library's relay, against real PostgreSQL and Kafka: encrypted in the outbox,
 * valid contracts on their topics, no personal data in the log, and an undecryptable row never skipped. The relay's own
 * behaviour (ordering, outages, row locks, metrics, cleanup) is tested in libs/outbox.
 */
@RelayIntegrationTest
class OutboxRelayIT {

    /** How Spring Kafka's logging producer listener prints message contents. */
    private static final String PAYLOAD_IN_LOG = "payload='";

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private TransferEventPublisher publisher;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private FieldCipher cipher;

    private OutboxRows rows;
    private TopicReader reader;

    @BeforeEach
    void setUp() {
        rows = new OutboxRows(jdbcClient, cipher);
        reader = new TopicReader(kafka.getBootstrapServers());
    }

    /**
     * Spring Kafka's default producer listener logs the whole message on a failed send; transfer events carry both
     * IBANs and the beneficiary name, which the listener in OutboxRelayConfig must keep out of the log.
     */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void failedSends_logNoPersonalData(CapturedOutput output) {
        Transfer transfer = Transfer.request(TransferId.newId(), order("100.00"), POLICY, NOW);
        pause(kafka);
        try {
            publishAll(transfer);
            relay.relayBacklog();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(output)
                    .contains("Exception thrown when sending a message")
                    .contains("errorType="));
        } finally {
            unpause(kafka);
        }

        // The listener cuts contents after 100 characters, so the personal data alone could slip past a check that
        // looks only for it: no message contents may be logged at all.
        assertThat(output).doesNotContain(PAYLOAD_IN_LOG)
                .doesNotContain(transfer.order().beneficiaryName().value())
                .doesNotContain(SOURCE_IBAN)
                .doesNotContain(TARGET_IBAN);
        String partitionKey = transfer.order().source().accountId().toString();
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            relay.relayBacklog();
            assertThat(jdbcClient.sql("SELECT COUNT(*) FROM outbox_event WHERE published_at IS NULL "
                    + "AND partition_key = :key").param("key", partitionKey).query(Long.class).single())
                    .isZero();
        });
    }

    /**
     * Each event goes to its own versioned topic, keyed by the source account and valid against its schema. The
     * outbox rows are encrypted (ADR-0014), the relay decrypts them, and the topics get the contract in plaintext: a
     * known limit until Kafka is secured in week 6.
     */
    @Test
    void postedTransfer_isEncryptedInTheOutboxAndReachesEveryTopicAsAValidContractKeyedByTheSourceAccount() {
        Transfer transfer = Transfer.request(TransferId.newId(), order("100.00"), POLICY, NOW);
        transfer.markPosted(NOW.plusSeconds(1));
        publishAll(transfer);
        assertThat(jdbcClient.sql("""
                        SELECT COUNT(*) FROM outbox_event
                         WHERE aggregate_id = :id
                           AND position(convert_to(:name, 'UTF8') IN payload_ciphertext) = 0
                           AND position(convert_to(:iban, 'UTF8') IN payload_ciphertext) = 0
                        """)
                .param("id", transfer.id().value()).param("name", BENEFICIARY_NAME).param("iban", TARGET_IBAN)
                .query(Long.class).single()).isEqualTo(3L);

        relay.relayBacklog();

        String partitionKey = transfer.order().source().accountId().toString();
        for (EventCatalog definition : List.of(EventCatalog.TRANSFER_REQUESTED_V1,
                EventCatalog.TRANSFER_APPROVED_V1, EventCatalog.TRANSFER_POSTED_V1)) {
            ConsumerRecord<String, String> message = reader.readKeys(definition.topic(), Set.of(partitionKey), 1)
                    .getFirst();
            assertThat(new ContractSchemaValidator().validate(definition, message.value())).isEmpty();
            assertThat(header(message, OutboxHeaders.EVENT_TYPE)).isEqualTo(definition.eventType());
            assertThat(header(message, OutboxHeaders.SCHEMA_VERSION)).isEqualTo("1");
            assertThat(jsonMapper.readTree(message.value()).get("eventId").asString())
                    .isEqualTo(header(message, OutboxHeaders.EVENT_ID));
            assertThat(jsonMapper.readTree(message.value()).get("payload").get("beneficiaryName").asString())
                    .isEqualTo(BENEFICIARY_NAME);
        }
    }

    /**
     * A row that cannot be decrypted is never skipped (ADR-0010): the round fails and rolls back, the row stays
     * unpublished, and the error names the row, not its contents.
     */
    @Test
    void rowWithAnotherRowsCiphertext_isNeitherPublishedNorSkipped() {
        String partitionKey = newKey();
        UUID moved = rows.addUnpublishedWithCiphertextOf(UUID.randomUUID(), partitionKey);
        try {
            assertThatThrownBy(relay::relayBacklog)
                    .isInstanceOf(FieldProtectionException.class)
                    .hasMessageContaining("outbox_event.payload of row " + moved)
                    .hasMessageNotContaining("marker");
            assertThat(rows.countUnpublished(List.of(moved))).isEqualTo(1);
        } finally {
            rows.delete(moved);
        }
        relay.relayBacklog();
    }

    private void publishAll(Transfer transfer) {
        List<TransferEvent> events = transfer.pullEvents();
        transactionTemplate.executeWithoutResult(status -> events.forEach(publisher::publish));
    }

    private static String newKey() {
        return UUID.randomUUID().toString();
    }

    private static void pause(KafkaContainer container) {
        container.getDockerClient().pauseContainerCmd(container.getContainerId()).exec();
    }

    private static void unpause(KafkaContainer container) {
        container.getDockerClient().unpauseContainerCmd(container.getContainerId()).exec();
    }

}
