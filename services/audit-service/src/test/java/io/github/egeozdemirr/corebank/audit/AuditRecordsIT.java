package io.github.egeozdemirr.corebank.audit;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.application.BuildSubjectIndexService;
import io.github.egeozdemirr.corebank.audit.application.RecordAuditEventService;
import io.github.egeozdemirr.corebank.audit.application.VerifyAuditChainService;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
 * ciphertext decrypted and masked, and the read itself recorded in the chain. Records are found by a correlation id of
 * their own, because the trail is shared with the other tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class, TestTokenConfiguration.class})
class AuditRecordsIT {

    private static final String RECORDS = "/audit/records";

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private RecordAuditEventService recordAuditEventService;

    @Autowired
    private VerifyAuditChainService verifyAuditChainService;

    @Autowired
    private BuildSubjectIndexService buildSubjectIndexService;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void recordsOfACorrelation_areListedNewestFirstWithMaskedMessages() {
        String correlationId = "corr-" + UUID.randomUUID();
        UUID requested = record(EventCatalog.TRANSFER_REQUESTED_V1, correlationId);
        UUID posted = record(EventCatalog.TRANSFER_POSTED_V1, correlationId);

        MvcTestResult result = list("?reason=AUDIT_SAMPLING&correlationId=" + correlationId);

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
    }

    @Test
    void eventTypeFilter_andPaging_workTogether() {
        String correlationId = "corr-" + UUID.randomUUID();
        UUID older = record(EventCatalog.TRANSFER_POSTED_V1, correlationId);
        record(EventCatalog.TRANSFER_REQUESTED_V1, correlationId);
        UUID newer = record(EventCatalog.TRANSFER_POSTED_V1, correlationId);

        String query = "?reason=AUDIT_SAMPLING&correlationId=" + correlationId + "&eventType=TransferPosted&size=1";
        JsonNode firstPage = read(list(query));
        JsonNode secondPage = read(list(query + "&page=1"));

        assertThat(eventIdsOf(firstPage)).containsExactly(newer);
        assertThat(eventIdsOf(secondPage)).containsExactly(older);
        assertThat(firstPage.get("totalRecords").asLong()).isEqualTo(2);
    }

    @Test
    void unfilteredList_startsWithTheNewestRecord() {
        UUID newest = record(EventCatalog.ACCOUNT_OPENED_V1, "corr-" + UUID.randomUUID());

        JsonNode page = read(list("?reason=AUDIT_SAMPLING&size=1"));

        assertThat(eventIdsOf(page)).containsExactly(newest);
    }

    /** The next page belongs to the list the first one began, though that read is a record of the chain by now. */
    @Test
    void readsAreRecorded_andDoNotShiftTheNextPage() {
        UUID older = record(EventCatalog.ACCOUNT_OPENED_V1, "corr-" + UUID.randomUUID());
        UUID newer = record(EventCatalog.ACCOUNT_OPENED_V1, "corr-" + UUID.randomUUID());

        JsonNode firstPage = read(list("?reason=INVESTIGATION&size=1"));
        JsonNode secondPage = read(list("?reason=INVESTIGATION&size=1&page=1&upTo=" + firstPage.get("upTo").asLong()));
        JsonNode reads = read(list("?reason=INVESTIGATION&eventType=AuditRecordsRead&size=2"));

        assertThat(eventIdsOf(firstPage)).containsExactly(newer);
        assertThat(eventIdsOf(secondPage)).containsExactly(older);
        assertThat(secondPage.get("totalRecords")).isEqualTo(firstPage.get("totalRecords"));
        JsonNode firstRead = reads.get("records").get(1);
        assertThat(firstRead.get("actorUserId").asString()).isEqualTo(TestTokens.AUDITOR_USER);
        JsonNode payload = firstRead.get("message").get("payload");
        assertThat(payload.get("reason").asString()).isEqualTo("INVESTIGATION");
        assertThat(payload.get("filterEventType").isNull()).isTrue();
        assertThat(payload.get("upTo")).isEqualTo(firstPage.get("upTo"));
        assertThat(payload.get("page").asInt()).isZero();
        assertThat(payload.get("returned").asInt()).isEqualTo(1);
        assertThat(verifyAuditChainService.verify().isValid()).as("the reads are links like any other").isTrue();
    }

    /** Who looked at a case, and who asked that, without reading a record that is about something else (ADR-0039). */
    @Test
    void recordsAreFoundByWhatTheyAreAbout_andSoIsTheSearchItself() {
        buildSubjectIndexService.build();
        UUID caseId = UUID.randomUUID();
        UUID viewed = recordMessage(EventCatalog.AML_VIEWED_V1, "corr-" + UUID.randomUUID(),
                "{\"payload\":{\"caseIds\":[\"%s\"]}}".formatted(caseId));
        record(EventCatalog.TRANSFER_POSTED_V1, "corr-" + UUID.randomUUID());
        String aboutTheCase = "?reason=INVESTIGATION&subjectType=CASE&subjectId=" + caseId;

        JsonNode first = read(list(aboutTheCase));
        JsonNode second = read(list(aboutTheCase));
        JsonNode looks = read(list(aboutTheCase + "&eventType=AmlViewed"));

        assertThat(eventIdsOf(first)).containsExactly(viewed);
        assertThat(first.get("unindexedRecords").isIntegralNumber()).isTrue();
        assertThat(second.get("totalRecords").asLong()).isEqualTo(2);
        JsonNode search = second.get("records").get(0);
        assertThat(search.get("eventType").asString()).isEqualTo("AuditRecordsRead");
        assertThat(search.get("message").get("payload").get("filterCaseId").asString()).isEqualTo(caseId.toString());
        assertThat(eventIdsOf(looks)).containsExactly(viewed);
        assertThat(eventIdsOf(read(list("?reason=INVESTIGATION&subjectType=ALERT&subjectId=" + caseId))))
                .as("the same id of another type").isEmpty();
    }

    @Test
    void withoutAuditRead_nothingIsListed() {
        MvcTestResult refused = mvc.get().uri(RECORDS).header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(
                TestTokens.forUser(TestTokens.ACCOUNT_ADMIN_USER).roles("ACCOUNT_ADMIN").sign())).exchange();

        assertThat(refused).hasStatus(HttpStatus.FORBIDDEN);
    }

    private UUID record(EventCatalog definition, String correlationId) {
        return recordMessage(definition, correlationId, null);
    }

    /** With this message, or with the test's usual one if it is null. */
    private UUID recordMessage(EventCatalog definition, String correlationId, String message) {
        UUID eventId = UUID.randomUUID();
        EventEnvelope envelope = new EventEnvelope(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), TestEvents.OCCURRED_AT, correlationId, TestEvents.ACTOR);
        recordAuditEventService.record(new AuditedEvent(envelope,
                message == null ? TestEvents.message(eventId, definition) : message));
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
