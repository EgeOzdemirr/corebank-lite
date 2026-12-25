package io.github.egeozdemirr.corebank.itgc.infrastructure.outbox;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.itgc.AccessReviewChangedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.AccessReviewChangedPayloadV1.Status;
import io.github.egeozdemirr.corebank.contracts.events.itgc.AccessReviewChangedPayloadV1.Step;
import io.github.egeozdemirr.corebank.contracts.events.itgc.AccessReviewChangedPayloadV1.Verdict;
import io.github.egeozdemirr.corebank.contracts.events.itgc.AccessReviewChangedV1;
import io.github.egeozdemirr.corebank.itgc.application.AccessReviewEvents;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.outbox.OutboxMessage;
import io.github.egeozdemirr.corebank.outbox.OutboxWriter;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores each step of an access review in the outbox (ADR-0007, ADR-0033), keyed by the review, whose id is the
 * correlation id too. MANDATORY: a step announced outside its transaction could vouch for a decision that was never
 * stored.
 */
@Component
class OutboxAccessReviewEvents implements AccessReviewEvents {

    private static final EventCatalog DEFINITION = EventCatalog.ACCESS_REVIEW_CHANGED_V1;
    private static final String ACCESS_REVIEW = "AccessReview";

    private final OutboxWriter writer;
    private final JsonMapper jsonMapper;

    OutboxAccessReviewEvents(OutboxWriter writer, JsonMapper jsonMapper) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void opened(AccessReview review) {
        append(review.openedBy(), review.openedAt(), stateOf(review).withStep(Step.OPENED));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void decided(AccessReview review, AccessDecision decision) {
        append(decision.decidedBy(), decision.decidedAt(), stateOf(review).withStep(Step.DECIDED)
                .withAccountId(decision.accountId()).withVerdict(Verdict.valueOf(decision.verdict().name())));
    }

    private static AccessReviewChangedPayloadV1 stateOf(AccessReview review) {
        return new AccessReviewChangedPayloadV1()
                .withReviewId(review.id())
                .withStatus(Status.valueOf(review.status().name()))
                .withAccountCount(review.accounts().size())
                .withDecidedCount(review.decisions().size());
    }

    private void append(String reviewer, Instant occurredAt, AccessReviewChangedPayloadV1 payload) {
        UUID eventId = UUID.randomUUID();
        AccessReviewChangedV1 event = new AccessReviewChangedV1()
                .withEventId(eventId)
                .withEventType(DEFINITION.eventType())
                .withSchemaVersion(DEFINITION.schemaVersion())
                .withOccurredAt(occurredAt)
                .withCorrelationId(payload.getReviewId().toString())
                .withActorUserId(reviewer)
                .withPayload(payload);
        writer.append(new OutboxMessage(eventId, DEFINITION.eventType(), DEFINITION.schemaVersion(),
                DEFINITION.topic(), payload.getReviewId().toString(), ACCESS_REVIEW, payload.getReviewId(),
                jsonMapper.writeValueAsString(event), occurredAt));
    }
}
