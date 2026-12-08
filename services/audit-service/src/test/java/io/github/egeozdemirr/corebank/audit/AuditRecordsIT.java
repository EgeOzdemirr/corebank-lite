package io.github.egeozdemirr.corebank.audit;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.application.RecordAuditEventService;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import io.github.egeozdemirr.corebank.audit.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.audit.support.TestTokens;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The audit record list against PostgreSQL (ADR-0021): the optional filters of the query, newest first, the stored
 * ciphertext decrypted and masked, and one access log line per read. Records are found by a correlation id of their
 * own, because the trail is shared with the other tests.
 */
// Spring Boot configures trace propagation only while export is on (ADR-0019); only the exporter is off.
@SpringBootTest(properties = "management.tracing.export.otlp.enabled=false")
@AutoConfigureTracing
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class, TestTokenConfiguration.class})
class AuditRecordsIT {

    private static final String RECORDS = "/audit/records";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private RecordAuditEventService recordAuditEventService;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void recordsOfACorrelation_areListedNewestFirstWithMaskedMessages(CapturedOutput output) {
        String correlationId = "corr-" + UUID.randomUUID();
        UUID requested = record(EventCatalog.TRANSFER_REQUESTED_V1, correlationId);
        UUID posted = record(EventCatalog.TRANSFER_POSTED_V1, correlationId);

        MvcTestResult result = list("?correlationId=" + correlationId);

        assertThat(result).hasStatusOk();
        JsonNode page = jsonMapper.readTree(result.getResponse().getContentAsByteArray());
        assertThat(eventIdsOf(page)).containsExactly(posted, requested);
        assertThat(page.get("totalRecords").asLong()).isEqualTo(2);
        JsonNode newest = page.get("records").get(0);
        assertThat(newest.get("messageReadable").asBoolean()).isTrue();
        assertThat(newest.get("hashFormat").asString()).isEqualTo("corebank-audit-chain/v2");
        assertThat(newest.get("message").get("payload").get("sourceIban").asString()).isEqualTo("****");
        assertThat(newest.get("message").get("eventId").asString()).isEqualTo(posted.toString());
        assertThat(result).bodyText().doesNotContain(TestEvents.PERSONAL_DATA_MARKER);
        assertThat(output.getAll()).contains("Audit records read: reader=" + TestTokens.AUDITOR_USER
                + ", page=0, size=20, correlationId=" + correlationId + ", eventType=any, returned=2")
                .doesNotContain(TestEvents.PERSONAL_DATA_MARKER)
                // The reader is named on purpose (ADR-0021); no line carries the events' actors as a field (ADR-0019).
                .contains("\"ecs\"")
                .doesNotContain("\"actorUserId\"");
    }

    @Test
    void eventTypeFilter_andPaging_workTogether() {
        String correlationId = "corr-" + UUID.randomUUID();
        UUID older = record(EventCatalog.TRANSFER_POSTED_V1, correlationId);
        record(EventCatalog.TRANSFER_REQUESTED_V1, correlationId);
        UUID newer = record(EventCatalog.TRANSFER_POSTED_V1, correlationId);

        JsonNode firstPage = read(list("?correlationId=" + correlationId + "&eventType=TransferPosted&size=1"));
        JsonNode secondPage = read(list("?correlationId=" + correlationId + "&eventType=TransferPosted&size=1&page=1"));

        assertThat(eventIdsOf(firstPage)).containsExactly(newer);
        assertThat(eventIdsOf(secondPage)).containsExactly(older);
        assertThat(firstPage.get("totalRecords").asLong()).isEqualTo(2);
    }

    @Test
    void unfilteredList_startsWithTheNewestRecord() {
        UUID newest = record(EventCatalog.ACCOUNT_OPENED_V1, "corr-" + UUID.randomUUID());

        JsonNode page = read(list("?size=1"));

        assertThat(eventIdsOf(page)).containsExactly(newest);
    }

    @Test
    void withoutAuditRead_nothingIsListed() {
        MvcTestResult refused = mvc.get().uri(RECORDS).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(
                TestTokens.forUser(TestTokens.ACCOUNT_ADMIN_USER).roles("ACCOUNT_ADMIN").sign())).exchange();

        assertThat(refused).hasStatus(HttpStatus.FORBIDDEN);
    }

    private UUID record(EventCatalog definition, String correlationId) {
        UUID eventId = UUID.randomUUID();
        EventEnvelope envelope = new EventEnvelope(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), TestEvents.OCCURRED_AT, correlationId, TestEvents.ACTOR);
        recordAuditEventService.record(new AuditedEvent(envelope, TestEvents.message(eventId, definition)));
        return eventId;
    }

    private MvcTestResult list(String query) {
        return mvc.get().uri(RECORDS + query)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.auditor())).exchange();
    }

    private JsonNode read(MvcTestResult result) {
        assertThat(result).hasStatusOk();
        return jsonMapper.readTree(result.getResponse().getContentAsByteArray());
    }

    private static List<UUID> eventIdsOf(JsonNode page) {
        List<UUID> ids = new ArrayList<>();
        page.get("records").forEach(record -> ids.add(UUID.fromString(record.get("eventId").asString())));
        return ids;
    }
}
