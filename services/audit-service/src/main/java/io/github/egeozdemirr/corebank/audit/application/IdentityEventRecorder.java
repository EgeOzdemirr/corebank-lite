package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.CollectionPositions;
import io.github.egeozdemirr.corebank.audit.application.port.IdentityEventMessages;
import io.github.egeozdemirr.corebank.audit.application.port.ProcessedEvents;
import io.github.egeozdemirr.corebank.audit.domain.identity.AdministrationEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.CollectionPosition;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.MissingEvents;
import io.github.egeozdemirr.corebank.audit.domain.identity.UserEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Appends the identity provider's events to the audit chain (ADR-0035). The records and the position they lead to are
 * one transaction, so nothing is skipped or recorded twice, whenever the service stops.
 */
@Component
public class IdentityEventRecorder {

    /** Who records what no user asked for (ADR-0008); also the job's name. */
    public static final String JOB = "identity-events";
    static final String MISSING = "IdentityEventsMissing";
    private static final String SYSTEM_ACTOR = "system:" + JOB;
    private static final String NOBODY_KNOWN = "unknown";
    private static final int SCHEMA_VERSION = 1;

    private final ProcessedEvents processedEvents;
    private final AuditChainRecorder chain;
    private final CollectionPositions positions;
    private final IdentityEventMessages messages;
    private final Clock clock;

    public IdentityEventRecorder(ProcessedEvents processedEvents, AuditChainRecorder chain,
                                 CollectionPositions positions, IdentityEventMessages messages, Clock clock) {
        this.processedEvents = processedEvents;
        this.chain = chain;
        this.positions = positions;
        this.messages = messages;
        this.clock = clock;
    }

    /** Records the events that belong in the trail and are not in it yet; returns how many that were. */
    @Transactional
    public int record(List<IdentityEvent> events, CollectionPosition reached) {
        List<IdentityEvent> missingInTrail = events.stream().filter(IdentityEvent::isRecorded)
                .filter(event -> processedEvents.markProcessed(event.id(), clock.instant())).toList();
        positions.save(reached);
        missingInTrail.forEach(event -> append(event, reached));
        return missingInTrail.size();
    }

    @Transactional
    public void recordMissing(MissingEvents missing, CollectionPosition reached) {
        positions.save(reached);
        UUID id = UUID.randomUUID();
        EventEnvelope envelope = new EventEnvelope(id, MISSING, SCHEMA_VERSION, missing.source().recordedAs(),
                clock.instant(), id.toString(), SYSTEM_ACTOR);
        chain.append(new AuditedEvent(envelope, messages.messageOf(envelope, missing)));
    }

    private void append(IdentityEvent event, CollectionPosition reached) {
        EventEnvelope envelope = envelopeOf(event, reached);
        chain.append(new AuditedEvent(envelope, messages.messageOf(envelope, event)));
    }

    private static EventEnvelope envelopeOf(IdentityEvent event, CollectionPosition reached) {
        String actor = event.actorId() == null ? NOBODY_KNOWN : event.actorId();
        return new EventEnvelope(event.id(), typeOf(event), SCHEMA_VERSION, reached.source().recordedAs(),
                event.occurredAt(), event.id().toString(), actor);
    }

    private static String typeOf(IdentityEvent event) {
        return switch (event) {
            case UserEvent user -> "IdentityUserEvent";
            case AdministrationEvent administration -> "IdentityAdministrationEvent";
        };
    }
}
