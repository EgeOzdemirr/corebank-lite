package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.aml.application.EvidenceEvents;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidencePackGeneratedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidencePackGeneratedV1;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores the digest of a new evidence pack in the outbox (ADR-0007, ADR-0034), keyed like the case's steps. MANDATORY:
 * a digest announced outside the transaction could vouch for a pack that was never stored.
 */
@Component
class OutboxEvidenceEvents implements EvidenceEvents {

    private static final String CASE = "AmlCase";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;

    OutboxEvidenceEvents(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void generated(EvidencePack pack) {
        EventCatalog definition = EventCatalog.AML_EVIDENCE_PACK_GENERATED_V1;
        UUID eventId = UUID.randomUUID();
        StaffAction approval = pack.approval();
        AmlEvidencePackGeneratedV1 event = new AmlEvidencePackGeneratedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(approval.at())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(approval.by().value())
                .withPayload(new AmlEvidencePackGeneratedPayloadV1()
                        .withCaseId(pack.caseId().value())
                        .withAccountId(pack.account().value())
                        .withCaseVersion(pack.caseVersion())
                        .withManifestSha256(pack.manifestDigest().hex())
                        .withGeneratedAt(approval.at()));
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), pack.account().toString(), CASE, pack.caseId().value(),
                jsonMapper.writeValueAsString(event), approval.at()));
    }
}
