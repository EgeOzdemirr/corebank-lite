package io.github.egeozdemirr.corebank.aml.infrastructure.outbox;

import io.github.egeozdemirr.corebank.aml.application.CaseworkEvents;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseChange;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.DataReveal;
import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.casework.RevealSubject;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlAlertTriagedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlAlertTriagedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlCaseChangedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlCaseChangedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlPersonalDataRevealedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlPersonalDataRevealedV1;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Translates decisions about alerts and the steps of cases into the published contracts and stores them in the outbox
 * (ADR-0007, ADR-0032), keyed by the account they are about. MANDATORY: an outbox row written outside the business
 * transaction breaks the outbox.
 */
@Component
class OutboxCaseworkEvents implements CaseworkEvents {

    private static final String ALERT = "AmlAlert";
    private static final String CASE = "AmlCase";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;
    private final RequestContext requestContext;
    private final RevealMetrics revealMetrics;

    OutboxCaseworkEvents(OutboxWriter writer, JsonMapper jsonMapper, RequestContext requestContext,
                         RevealMetrics revealMetrics) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
        this.requestContext = requestContext;
        this.revealMetrics = revealMetrics;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void decided(Dismissal dismissal) {
        EventCatalog definition = EventCatalog.AML_ALERT_TRIAGED_V1;
        UUID eventId = UUID.randomUUID();
        StaffAction action = dismissal.latestAction();
        AmlAlertTriagedV1 event = new AmlAlertTriagedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(action.at())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(action.by().value())
                .withPayload(payload(dismissal));
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), dismissal.account().toString(), ALERT, dismissal.alert().value(),
                jsonMapper.writeValueAsString(event), action.at()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void changed(CaseChange change) {
        EventCatalog definition = EventCatalog.AML_CASE_CHANGED_V1;
        UUID eventId = UUID.randomUUID();
        AmlCase after = change.after();
        AmlCaseChangedV1 event = new AmlCaseChangedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(change.step().at())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(change.step().actor().value())
                .withPayload(payload(after, change.step()));
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), after.account().toString(), CASE, after.id().value(),
                jsonMapper.writeValueAsString(event), change.step().at()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void revealed(DataReveal reveal) {
        EventCatalog definition = EventCatalog.AML_PERSONAL_DATA_REVEALED_V1;
        UUID eventId = UUID.randomUUID();
        StaffAction opened = reveal.opened();
        AmlPersonalDataRevealedV1 event = new AmlPersonalDataRevealedV1()
                .withEventId(eventId)
                .withEventType(definition.eventType())
                .withSchemaVersion(definition.schemaVersion())
                .withOccurredAt(opened.at())
                .withCorrelationId(requestContext.correlationId())
                .withActorUserId(opened.by().value())
                .withPayload(payload(reveal));
        boolean ofAlert = reveal.subject() instanceof RevealSubject.DismissalNote;
        writer.append(new OutboxMessage(eventId, definition.eventType(), definition.schemaVersion(),
                definition.topic(), reveal.account().toString(), ofAlert ? ALERT : CASE, aggregateId(reveal.subject()),
                jsonMapper.writeValueAsString(event), opened.at()));
        revealMetrics.revealed(RevealedData.of(reveal.subject()), reveal.reason());
    }

    private static UUID aggregateId(RevealSubject subject) {
        return switch (subject) {
            case RevealSubject.CaseTransferParties parties -> parties.caseId().value();
            case RevealSubject.CaseNotes notes -> notes.caseId().value();
            case RevealSubject.DismissalNote note -> note.alert().value();
        };
    }

    private static AmlPersonalDataRevealedPayloadV1 payload(DataReveal reveal) {
        AmlPersonalDataRevealedPayloadV1 payload = new AmlPersonalDataRevealedPayloadV1()
                .withAccountId(reveal.account().value())
                .withReasonCode(AmlPersonalDataRevealedPayloadV1.ReasonCode.valueOf(reveal.reason().name()))
                .withRevealedAt(reveal.opened().at());
        return switch (reveal.subject()) {
            case RevealSubject.CaseTransferParties parties -> payload
                    .withSubject(AmlPersonalDataRevealedPayloadV1.Subject.TRANSFER_PARTIES)
                    .withCaseId(parties.caseId().value())
                    .withTransferId(parties.transfer().value());
            case RevealSubject.CaseNotes notes -> payload
                    .withSubject(AmlPersonalDataRevealedPayloadV1.Subject.CASE_NOTES)
                    .withCaseId(notes.caseId().value())
                    .withCaseVersion(notes.version());
            case RevealSubject.DismissalNote note -> payload
                    .withSubject(AmlPersonalDataRevealedPayloadV1.Subject.DISMISSAL_NOTE)
                    .withAlertId(note.alert().value());
        };
    }

    private static AmlAlertTriagedPayloadV1 payload(Dismissal dismissal) {
        AmlAlertTriagedPayloadV1 payload = new AmlAlertTriagedPayloadV1()
                .withAlertId(dismissal.alert().value())
                .withAccountId(dismissal.account().value())
                .withDecision(AmlAlertTriagedPayloadV1.Decision.DISMISSED)
                .withReasonCode(AmlAlertTriagedPayloadV1.ReasonCode.valueOf(dismissal.reason().name()))
                .withSampledForReview(dismissal.sampled())
                .withDismissedBy(dismissal.dismissed().by().value())
                .withDismissedAt(dismissal.dismissed().at());
        dismissal.review().ifPresent(review -> payload.withDecision(dismissal.isOverturned()
                        ? AmlAlertTriagedPayloadV1.Decision.DISMISSAL_OVERTURNED
                        : AmlAlertTriagedPayloadV1.Decision.DISMISSAL_UPHELD)
                .withReviewedBy(review.reviewed().by().value())
                .withReviewedAt(review.reviewed().at()));
        return payload;
    }

    private static AmlCaseChangedPayloadV1 payload(AmlCase after, CaseStep step) {
        AmlCaseChangedPayloadV1 payload = new AmlCaseChangedPayloadV1()
                .withCaseId(after.id().value())
                .withAccountId(after.account().value())
                .withVersion(after.version())
                .withAction(AmlCaseChangedPayloadV1.Action.valueOf(step.action().name()))
                .withStatus(AmlCaseChangedPayloadV1.Status.valueOf(after.status().name()))
                .withAlertIds(step.alerts().stream().map(AlertId::value).toList())
                .withOpenedBy(after.opened().by().value());
        after.customer().ifPresent(customer -> payload.setCustomerId(customer.value()));
        step.reason().ifPresent(reason -> payload.setReasonCode(reason.name()));
        after.assignee().ifPresent(assignee -> payload.setAssignedTo(assignee.value()));
        after.proposal().ifPresent(proposal -> payload
                .withOutcome(AmlCaseChangedPayloadV1.Outcome.valueOf(proposal.outcome().name()))
                .withProposedBy(proposal.proposed().by().value()));
        after.closed().ifPresent(closed -> payload.setClosedBy(closed.by().value()));
        return payload;
    }
}
