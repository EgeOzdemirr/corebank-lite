package io.github.egeozdemirr.corebank.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** The writer stores an event in the business transaction, encoded for its row, and numbered by the database. */
@RelayIntegrationTest
class OutboxWriterIT {

    private static final Instant OCCURRED_AT = Instant.parse("2026-12-10T08:00:00Z");

    @Autowired
    private OutboxWriter writer;

    @Autowired
    private OutboxRelay relay;

    @Autowired
    private OutboxPayloadCodec codec;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void eventWrittenInATransaction_isStoredEncodedAndUnpublished() {
        OutboxMessage event = event(UUID.randomUUID());

        transactionTemplate.executeWithoutResult(status -> writer.append(event));

        Map<String, Object> row = jdbcClient.sql("SELECT * FROM outbox_event WHERE id = :id")
                .param("id", event.eventId()).query().singleRow();
        assertThat(row).containsEntry("aggregate_type", "Record")
                .containsEntry("aggregate_id", event.aggregateId())
                .containsEntry("event_type", OutboxRows.EVENT_TYPE)
                .containsEntry("schema_version", 1)
                .containsEntry("topic", OutboxRows.TOPIC)
                .containsEntry("partition_key", event.partitionKey())
                .containsEntry("published_at", null)
                .containsEntry("trace_parent", null);
        assertThat(codec.decode((byte[]) row.get("payload_ciphertext"), event.eventId())).isEqualTo(event.message());
        relay.relayBacklog();
    }

    /** The database numbers the rows in the order they were written, which is the publishing order. */
    @Test
    void eventsWrittenOneAfterTheOther_areNumberedInThatOrder() {
        List<OutboxMessage> events = List.of(event(UUID.randomUUID()), event(UUID.randomUUID()));

        transactionTemplate.executeWithoutResult(status -> events.forEach(writer::append));

        List<UUID> bySequence = jdbcClient
                .sql("SELECT id FROM outbox_event WHERE id IN (:ids) ORDER BY sequence_number")
                .param("ids", events.stream().map(OutboxMessage::eventId).toList()).query(UUID.class).list();
        assertThat(bySequence).containsExactly(events.get(0).eventId(), events.get(1).eventId());
        relay.relayBacklog();
    }

    /** Written outside the business transaction, the row could survive a rolled-back change or be lost with it. */
    @Test
    void eventOutsideATransaction_isRefused() {
        OutboxMessage event = event(UUID.randomUUID());

        assertThatThrownBy(() -> writer.append(event))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(event.eventId().toString());
        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM outbox_event WHERE id = :id").param("id", event.eventId())
                .query(Long.class).single()).isZero();
    }

    @Test
    void eventOfARolledBackTransaction_isNotStored() {
        OutboxMessage event = event(UUID.randomUUID());

        transactionTemplate.executeWithoutResult(status -> {
            writer.append(event);
            status.setRollbackOnly();
        });

        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM outbox_event WHERE id = :id").param("id", event.eventId())
                .query(Long.class).single()).isZero();
    }

    /** The message may hold personal data: a log line or exception that prints the event must leave it out. */
    @Test
    void message_isLeftOutOfTheEventsText() {
        OutboxMessage event = event(UUID.randomUUID());

        assertThat(event.toString()).contains(event.eventId().toString()).doesNotContain(event.message());
    }

    private static OutboxMessage event(UUID aggregateId) {
        UUID eventId = UUID.randomUUID();
        return new OutboxMessage(eventId, OutboxRows.EVENT_TYPE, 1, OutboxRows.TOPIC, aggregateId.toString(),
                "Record", aggregateId, "{\"holderName\":\"Ayşe Yılmaz\",\"eventId\":\"" + eventId + "\"}",
                OCCURRED_AT);
    }
}
