package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.CollectionPositions;
import io.github.egeozdemirr.corebank.audit.application.port.IdentityEvents;
import io.github.egeozdemirr.corebank.audit.domain.identity.CollectionPosition;
import io.github.egeozdemirr.corebank.audit.domain.identity.CollectionPosition.SeenEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import io.github.egeozdemirr.corebank.audit.domain.identity.MissingEvents;
import io.github.egeozdemirr.corebank.audit.domain.identity.MissingEvents.Reason;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Brings the identity provider's events into the audit chain before it lets them expire (ADR-0035). Every run reads on
 * from where the last one stopped. Where events are lost, the trail says from when to when: a gap nobody mentions would
 * look like a quiet time.
 */
@Service
public class CollectIdentityEventsService {

    private static final Logger LOG = LoggerFactory.getLogger(CollectIdentityEventsService.class);

    private final IdentityEvents identityEvents;
    private final CollectionPositions positions;
    private final IdentityEventRecorder recorder;
    private final IdentityEventRules rules;
    private final Clock clock;

    public CollectIdentityEventsService(IdentityEvents identityEvents, CollectionPositions positions,
                                        IdentityEventRecorder recorder, IdentityEventRules rules, Clock clock) {
        this.identityEvents = identityEvents;
        this.positions = positions;
        this.recorder = recorder;
        this.rules = rules;
        this.clock = clock;
    }

    /** False if the identity provider does not record what this list should hold, which somebody has to put right. */
    public boolean collect(IdentityEventSource source) {
        Instant now = clock.instant();
        CollectionPosition position = positions.find(source).orElseGet(() -> CollectionPosition.start(source));
        boolean recording = identityEvents.areRecorded(source);
        CollectionPosition start = recording ? afterWhatIsMissing(position, now) : afterRecordingStopped(position);
        readToTheEnd(start, now);
        return recording;
    }

    /** On record once, however long it lasts; the job fails in every run meanwhile. */
    private CollectionPosition afterRecordingStopped(CollectionPosition position) {
        if (position.recordingOff()) {
            return position;
        }
        return recordMissing(new MissingEvents(position.source(), Reason.RECORDING_OFF, position.completeAt(), null),
                position.afterRecordingStopped());
    }

    /** After a loss the whole list is read anew; what the trail already has is not recorded again. */
    private CollectionPosition afterWhatIsMissing(CollectionPosition position, Instant now) {
        return missingSince(position, now)
                .map(missing -> recordMissing(missing, CollectionPosition.start(position.source())))
                .orElse(position);
    }

    private CollectionPosition recordMissing(MissingEvents missing, CollectionPosition reached) {
        recorder.recordMissing(missing, reached);
        LOG.error("Identity events are missing from the audit trail: source={}, reason={}, from={}, until={}",
                missing.source(), missing.reason(), missing.from(), missing.until());
        return reached;
    }

    private Optional<MissingEvents> missingSince(CollectionPosition position, Instant now) {
        Instant oldestKept = now.minus(rules.retention());
        Instant complete = position.completeAt();
        if (position.recordingOff()) {
            return Optional.of(new MissingEvents(position.source(), Reason.RECORDING_OFF, complete, now));
        }
        if (complete != null && complete.isBefore(oldestKept)) {
            return Optional.of(new MissingEvents(position.source(), Reason.EXPIRED, complete, oldestKept));
        }
        return position.expectedSince(oldestKept).filter(seen -> !isStillThere(position.source(), seen))
                .map(gone -> new MissingEvents(position.source(), Reason.EVENTS_GONE, gone.occurredAt(), now));
    }

    private boolean isStillThere(IdentityEventSource source, SeenEvent seen) {
        return identityEvents.readFrom(source, seen.occurredAt(), rules.pageSize()).stream()
                .anyMatch(event -> event.id().equals(seen.id()));
    }

    /**
     * Pages by time, not by number: events that expire meanwhile would move the numbers and some events would be passed
     * over. What two pages share is recorded once.
     */
    private void readToTheEnd(CollectionPosition start, Instant now) {
        CollectionPosition position = start;
        Instant next = start.readFrom(rules.overlap());
        int recorded = 0;
        boolean more = true;
        while (more) {
            List<IdentityEvent> page = identityEvents.readFrom(position.source(), next, rules.pageSize());
            more = page.size() == rules.pageSize();
            if (!page.isEmpty()) {
                IdentityEvent last = page.getLast();
                requireProgress(more, next, last);
                position = position.seen(last);
                next = last.occurredAt();
            }
            if (!more) {
                position = position.complete(now);
            }
            recorded += recorder.record(page, position);
        }
        if (recorded > 0) {
            LOG.info("Identity events recorded: source={}, recorded={}", position.source(), recorded);
        }
    }

    /** A page full of events of one moment would be read for ever; failing raises the alarm, skipping would hide it. */
    private static void requireProgress(boolean more, Instant from, IdentityEvent last) {
        if (more && !last.occurredAt().isAfter(from)) {
            throw new IllegalStateException("More identity events at one moment than a page holds");
        }
    }
}
