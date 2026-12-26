package io.github.egeozdemirr.corebank.audit.infrastructure.viewing;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.application.AuditRecordFilter;
import io.github.egeozdemirr.corebank.audit.application.AuditTrailRead;
import io.github.egeozdemirr.corebank.audit.application.PageQuery;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.domain.viewing.ReadReason;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class JsonAuditTrailReadMessagesTest {

    private static final UUID EVENT_ID = UUID.fromString("5d0c8f1a-0000-4000-8000-000000000001");

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final JsonAuditTrailReadMessages messages = new JsonAuditTrailReadMessages(jsonMapper);

    /** The envelope of every other event, and ids, codes and counts only; a filter not set is null, not left out. */
    @Test
    void messageHoldsTheEnvelopeAndWhatWasRead() {
        EventEnvelope envelope = new EventEnvelope(EVENT_ID, "AuditRecordsRead", 1, "local:audit-service",
                Instant.parse("2026-12-26T10:00:00Z"), "corr-1", "reader-1");
        AuditTrailRead read = new AuditTrailRead(ReadReason.INVESTIGATION,
                new AuditRecordFilter(null, "TransferPosted"), new PageQuery(1, 20), 42, 5, 25);

        JsonNode message = jsonMapper.readTree(messages.messageOf(envelope, read));

        assertThat(message).isEqualTo(jsonMapper.readTree("""
                {"eventId":"5d0c8f1a-0000-4000-8000-000000000001","eventType":"AuditRecordsRead","schemaVersion":1,
                 "occurredAt":"2026-12-26T10:00:00Z","correlationId":"corr-1","actorUserId":"reader-1",
                 "payload":{"reason":"INVESTIGATION","filterCorrelationId":null,"filterEventType":"TransferPosted",
                            "upTo":42,"page":1,"size":20,"returned":5,"totalRecords":25}}"""));
    }
}
