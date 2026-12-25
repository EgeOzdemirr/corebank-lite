package io.github.egeozdemirr.corebank.itgc.infrastructure.outbox;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcControlRunCompletedPayloadV1.Outcome;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcControlRunCompletedPayloadV1.UnavailableReason;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcControlRunCompletedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcControlRunCompletedV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.UnavailableTestV1;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunEvents;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.Concluded;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.SourceUnavailable;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores a control's result in the outbox (ADR-0007, ADR-0033), keyed by the control. The run itself is what caused the
 * event, so its id is the correlation id. MANDATORY: a result announced outside its transaction could vouch for a run
 * that was never stored.
 */
@Component
class OutboxControlRunEvents implements ControlRunEvents {

    private static final EventCatalog DEFINITION = EventCatalog.ITGC_CONTROL_RUN_COMPLETED_V1;
    private static final String CONTROL_RUN = "ControlRun";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;

    OutboxControlRunEvents(OutboxWriter writer, JsonMapper jsonMapper) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void completed(ControlRun run) {
        UUID eventId = UUID.randomUUID();
        ItgcControlRunCompletedV1 event = new ItgcControlRunCompletedV1()
                .withEventId(eventId)
                .withEventType(DEFINITION.eventType())
                .withSchemaVersion(DEFINITION.schemaVersion())
                .withOccurredAt(run.finishedAt())
                .withCorrelationId(run.id().toString())
                .withActorUserId(run.control().id().systemActor())
                .withPayload(payloadOf(run));
        writer.append(new OutboxMessage(eventId, DEFINITION.eventType(), DEFINITION.schemaVersion(),
                DEFINITION.topic(), run.control().id().value(), CONTROL_RUN, run.id(),
                jsonMapper.writeValueAsString(event), run.finishedAt()));
    }

    private static ItgcControlRunCompletedPayloadV1 payloadOf(ControlRun run) {
        ItgcControlRunCompletedPayloadV1 payload = new ItgcControlRunCompletedPayloadV1()
                .withRunId(run.id())
                .withControlId(run.control().id().value())
                .withControlVersion(run.control().version())
                .withBasis(run.control().basis())
                .withOutcome(Outcome.valueOf(run.outcome().name()))
                .withUnavailableReason(run.result().unavailableReason()
                        .map(reason -> UnavailableReason.valueOf(reason.announcedAs().name())).orElse(null))
                .withAuditPeriodVersion(run.period().map(AuditPeriod::version).orElse(null))
                .withAuditPeriodStart(run.period().map(AuditPeriod::startsAt).orElse(null))
                .withStartedAt(run.startedAt())
                .withFinishedAt(run.finishedAt());
        return switch (run.result()) {
            case Concluded concluded -> payload.withPopulationSize(concluded.populationSize())
                    .withSampleSize(concluded.sample().items().size())
                    .withFindingCount(concluded.findings().size())
                    .withAcceptedFindingCount(concluded.acceptedFindings().size())
                    .withFindingCountBeforePeriod(concluded.beforePeriod().findings().size())
                    .withUnavailableTests(concluded.unavailableTests().stream().map(test -> new UnavailableTestV1()
                            .withTest(test.test()).withReason(test.reason().name())).toList());
            case SourceUnavailable withoutSource -> payload.withPopulationSize(0).withSampleSize(0).withFindingCount(0);
        };
    }
}
