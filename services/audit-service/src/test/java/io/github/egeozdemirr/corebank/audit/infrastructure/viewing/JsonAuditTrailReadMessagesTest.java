package io.github.egeozdemirr.corebank.audit.infrastructure.viewing;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.application.AuditRecordFilter;
import io.github.egeozdemirr.corebank.audit.application.AuditTrailRead;
import io.github.egeozdemirr.corebank.audit.application.PageQuery;
import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.domain.viewing.ReadReason;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class JsonAuditTrailReadMessagesTest {

    private static final UUID EVENT_ID = UUID.fromString("5d0c8f1a-0000-4000-8000-000000000001");

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final JsonAuditTrailReadMessages messages = new JsonAuditTrailReadMessages(jsonMapper);

    /** The envelope of every other event, and ids, codes and counts only; a filter not set is null, not left out. */
    @Test
    void messageHoldsTheEnvelopeAndWhatWasRead() {
        EventEnvelope envelope = new EventEnvelope(EVENT_ID, "AuditRecordsRead", 2, "local:audit-service",
                Instant.parse("2026-12-26T10:00:00Z"), "corr-1", "reader-1");
        AuditTrailRead read = new AuditTrailRead(ReadReason.INVESTIGATION,
                new AuditRecordFilter(null, "TransferPosted", null), new PageQuery(1, 20), 42, 5, 25);

        JsonNode message = jsonMapper.readTree(messages.messageOf(envelope, read));

        assertThat(message).isEqualTo(jsonMapper.readTree("""
                {"eventId":"5d0c8f1a-0000-4000-8000-000000000001","eventType":"AuditRecordsRead","schemaVersion":2,
                 "occurredAt":"2026-12-26T10:00:00Z","correlationId":"corr-1","actorUserId":"reader-1",
                 "payload":{"reason":"INVESTIGATION","filterCorrelationId":null,"filterEventType":"TransferPosted",
                            "upTo":42,"page":1,"size":20,"returned":5,"totalRecords":25}}"""));
    }

    /** The field says of which type the id is; SubjectRules names the same ones. */
    @ParameterizedTest
    @CsvSource({"ACCOUNT,filterAccountId", "TRANSFER,filterTransferId", "CUSTOMER,filterCustomerId",
            "ALERT,filterAlertId", "CASE,filterCaseId", "WHITELIST_ENTRY,filterWhitelistEntryId"})
    void theSubjectThatWasSearchedFor_isNamedByItsType(SubjectType type, String field) {
        AuditTrailRead read = new AuditTrailRead(ReadReason.INVESTIGATION,
                new AuditRecordFilter(null, null, new Subject(type, EVENT_ID)), new PageQuery(0, 20), 42, 5, 5);

        JsonNode payload = jsonMapper.readTree(messages.messageOf(TestEvents.envelope(EVENT_ID), read))
                .get("payload");

        assertThat(payload.get(field).asString()).isEqualTo(EVENT_ID.toString());
        assertThat(payload.propertyStream().filter(property -> property.getKey().endsWith("Id")))
                .as("besides the correlation id's").hasSize(2);
    }
}
