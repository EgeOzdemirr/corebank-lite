package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A row of the transactional outbox. It is written in the same transaction as the business change; the relay
 * ({@code outbox.relay}, ADR-0007) publishes unpublished rows to {@link #topic} and sets {@code published_at}. The
 * database assigns {@code sequence_number}, the publishing order, so it is not mapped here. The event message is
 * stored only as ciphertext bound to the row, because it carries both IBANs and the beneficiary's name
 * (ADR-0014).
 */
@Entity
@Table(name = "outbox_event")
class OutboxEventJpaEntity {

    /** Equals the envelope's eventId, so consumers can deduplicate across relay retries. */
    @Id
    private UUID id;

    @Column(name = "aggregate_type", nullable = false, length = 64)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "schema_version", nullable = false)
    private int schemaVersion;

    @Column(nullable = false, length = 128)
    private String topic;

    @Column(name = "partition_key", nullable = false, length = 64)
    private String partitionKey;

    @Column(name = "payload_ciphertext", nullable = false)
    private byte[] payloadCiphertext;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    /** W3C traceparent of the work that wrote the event, if it was traced (ADR-0019). */
    @Column(name = "trace_parent", length = 55)
    private String traceParent;

    protected OutboxEventJpaEntity() {
        // required by JPA
    }

    OutboxEventJpaEntity(UUID eventId, EventCatalog definition, String aggregateType, UUID aggregateId,
                         String partitionKey, byte[] payloadCiphertext, Instant occurredAt,
                         String traceParent) {
        this.id = eventId;
        this.eventType = definition.eventType();
        this.schemaVersion = definition.schemaVersion();
        this.topic = definition.topic();
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.partitionKey = partitionKey;
        this.payloadCiphertext = payloadCiphertext.clone();
        this.occurredAt = occurredAt;
        this.traceParent = traceParent;
    }
}
