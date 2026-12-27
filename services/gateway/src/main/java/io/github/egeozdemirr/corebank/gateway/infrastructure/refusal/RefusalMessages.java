package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.access.AccessRefusedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.access.AccessRefusedV1;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/** Writes refused requests as {@code AccessRefused} events (ADR-0036). */
final class RefusalMessages {

    static final EventCatalog EVENT = EventCatalog.ACCESS_REFUSED_V1;
    /** Nobody known asked for what a summary counts; the gateway wrote it (ADR-0008). */
    static final String SUMMARY_ACTOR = "system:refusal-summary";

    private final JsonMapper jsonMapper;

    RefusalMessages(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    /** Only for a request with a known user; the others are counted. */
    RefusalMessage of(RefusedRequest request) {
        String user = request.knownUser().orElseThrow();
        AccessRefusedPayloadV1 payload = new AccessRefusedPayloadV1()
                .withKind(AccessRefusedPayloadV1.Kind.REQUEST)
                .withPathTemplate(request.pathTemplate())
                .withMethod(request.method())
                .withStatus(request.status())
                .withCount(1)
                .withFirstRefusedAt(request.refusedAt())
                .withLastRefusedAt(request.refusedAt());
        return message(user, user, request.correlationId(), payload);
    }

    RefusalMessage of(RefusalSummary summary) {
        AccessRefusedPayloadV1 payload = new AccessRefusedPayloadV1()
                .withKind(AccessRefusedPayloadV1.Kind.SUMMARY)
                .withPathTemplate(summary.pathTemplate())
                .withStatus(summary.status())
                .withCount(summary.count())
                .withFirstRefusedAt(summary.firstRefusedAt())
                .withLastRefusedAt(summary.lastRefusedAt());
        return message(summary.pathTemplate(), SUMMARY_ACTOR, UUID.randomUUID().toString(), payload);
    }

    private RefusalMessage message(String key, String actor, String correlationId, AccessRefusedPayloadV1 payload) {
        AccessRefusedV1 event = new AccessRefusedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EVENT.eventType())
                .withSchemaVersion(EVENT.schemaVersion())
                .withOccurredAt(payload.getLastRefusedAt())
                .withCorrelationId(correlationId)
                .withActorUserId(actor)
                .withPayload(payload);
        return new RefusalMessage(key, jsonMapper.writeValueAsString(event), payload.getCount());
    }
}
