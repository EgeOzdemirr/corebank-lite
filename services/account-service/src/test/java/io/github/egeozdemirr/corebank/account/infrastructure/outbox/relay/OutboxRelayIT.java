package io.github.egeozdemirr.corebank.account.infrastructure.outbox.relay;

import static io.github.egeozdemirr.corebank.account.infrastructure.outbox.relay.TopicReader.header;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.account.application.OpenAccountCommand;
import io.github.egeozdemirr.corebank.account.application.OpenAccountService;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.account.domain.account.HolderName;
import io.github.egeozdemirr.corebank.account.domain.identity.Tckn;
import io.github.egeozdemirr.corebank.account.support.SyntheticData;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.FieldProtectionException;
import io.github.egeozdemirr.corebank.outbox.OutboxHeaders;
import io.github.egeozdemirr.corebank.outbox.OutboxRelay;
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
    private OpenAccountService openAccountService;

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
     * Spring Kafka's default producer listener logged the whole message on a failed send, IBAN and holder name
     * included; the listener in OutboxRelayConfig must keep both out of the log.
     */
    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void failedSends_logNoPersonalData(CapturedOutput output) {
        String holderName = SyntheticData.fullName();
        Account account;
        pause(kafka);
        try {
            account = openAccountService.open(new OpenAccountCommand(CustomerId.newId(), new HolderName(holderName),
                    new Tckn(SyntheticData.tckn()), TestAccounts.TRY, TestAccounts.money("50.00")));
            relay.relayBacklog();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(output)
                    .contains("Exception thrown when sending a message")
                    .contains("errorType="));
        } finally {
            unpause(kafka);
        }

        // The listener cuts contents after 100 characters, so the personal data alone could slip past a check that
        // looks only for it: no message contents may be logged at all.
        assertThat(output).doesNotContain(PAYLOAD_IN_LOG).doesNotContain(holderName)
                .doesNotContain(account.iban().value());
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            relay.relayBacklog();
            assertThat(jdbcClient.sql("SELECT COUNT(*) FROM outbox_event WHERE published_at IS NULL "
                    + "AND partition_key = :key").param("key", account.id().toString()).query(Long.class).single())
                    .isZero();
        });
    }

    /**
     * The outbox row is encrypted (ADR-0014), the relay decrypts it, and the topic gets the contract in plaintext: a
     * known limit until Kafka is secured in week 6.
     */
    @Test
    void openedAccount_isEncryptedInTheOutboxAndReachesItsTopicAsAValidContractKeyedByTheAccount() {
        String holderName = SyntheticData.fullName();
        Account account = openAccountService.open(new OpenAccountCommand(CustomerId.newId(),
                new HolderName(holderName), new Tckn(SyntheticData.tckn()), TestAccounts.TRY,
                TestAccounts.money("100.00")));
        assertThat(jdbcClient.sql("""
                        SELECT COUNT(*) FROM outbox_event
                         WHERE aggregate_id = :id AND position(convert_to(:name, 'UTF8') IN payload_ciphertext) = 0
                        """)
                .param("id", account.id().value()).param("name", holderName).query(Long.class).single())
                .isEqualTo(1L);

        relay.relayBacklog();

        String partitionKey = account.id().toString();
        ConsumerRecord<String, String> message = reader.readKeys(EventCatalog.ACCOUNT_OPENED_V1.topic(),
                Set.of(partitionKey), 1).getFirst();
        assertThat(new ContractSchemaValidator().validate(EventCatalog.ACCOUNT_OPENED_V1, message.value())).isEmpty();
        assertThat(header(message, OutboxHeaders.EVENT_TYPE)).isEqualTo("AccountOpened");
        assertThat(header(message, OutboxHeaders.SCHEMA_VERSION)).isEqualTo("1");
        assertThat(jsonMapper.readTree(message.value()).get("eventId").asString())
                .isEqualTo(header(message, OutboxHeaders.EVENT_ID));
        assertThat(jsonMapper.readTree(message.value()).get("payload").get("holderName").asString())
                .isEqualTo(holderName);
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
