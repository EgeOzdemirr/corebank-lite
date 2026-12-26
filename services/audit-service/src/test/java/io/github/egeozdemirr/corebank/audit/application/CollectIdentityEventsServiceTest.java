package io.github.egeozdemirr.corebank.audit.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.application.port.CollectionPositions;
import io.github.egeozdemirr.corebank.audit.domain.identity.CollectionPosition;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import io.github.egeozdemirr.corebank.audit.domain.identity.MissingEvents;
import io.github.egeozdemirr.corebank.audit.domain.identity.MissingEvents.Reason;
import io.github.egeozdemirr.corebank.audit.domain.identity.UserEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.application.port.IdentityEventMessages;
import io.github.egeozdemirr.corebank.audit.support.FakeIdentityProvider;
import io.github.egeozdemirr.corebank.audit.support.FakePayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.support.InMemoryAuditTrail;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Nothing the identity provider recorded is skipped or recorded twice, and what is lost is on record (ADR-0035). */
class CollectIdentityEventsServiceTest {

    private static final IdentityEventSource SOURCE = IdentityEventSource.USERS;
    private static final Instant START = Instant.parse("2026-12-27T09:00:00Z");
    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration OVERLAP = Duration.ofMinutes(5);
    private static final Duration KEPT_FOR = Duration.ofDays(89);
    private static final int PAGE_SIZE = 3;

    private final InMemoryAuditTrail trail = new InMemoryAuditTrail();
    private final FakeIdentityProvider keycloak = new FakeIdentityProvider();
    private final Positions positions = new Positions();
    private final Messages messages = new Messages();
    private final MovingClock clock = new MovingClock();
    private final CollectIdentityEventsService service = new CollectIdentityEventsService(keycloak, positions,
            new IdentityEventRecorder(trail, new AuditChainRecorder(trail, trail, new FakePayloadEncryptor(), clock),
                    positions, messages, clock),
            new IdentityEventRules(PAGE_SIZE, OVERLAP, KEPT_FOR), clock);

    @Test
    void everyEventIsRecordedOnce_overSeveralPagesAndRuns() {
        UserEvent[] events = new UserEvent[8];
        for (int index = 0; index < events.length; index++) {
            events[index] = login(START.minusSeconds(100 - index));
        }
        keycloak.has(events);

        assertThat(service.collect(SOURCE)).isTrue();
        clock.advance(MINUTE);
        UserEvent later = login(clock.instant());
        keycloak.has(later);
        service.collect(SOURCE);
        service.collect(SOURCE);

        List<UUID> expected = new ArrayList<>(List.of(events).stream().map(IdentityEvent::id).toList());
        expected.add(later.id());
        assertThat(recordedIds()).containsExactlyElementsOf(expected);
        assertThat(messages.missing).isEmpty();
    }

    @Test
    void aRecordNamesTheAccountTheListAndTheTimeOfTheEvent() {
        UserEvent login = login(START.minusSeconds(3));
        UserEvent unknown = new UserEvent(UUID.randomUUID(), START, "LOGIN_ERROR", "user_not_found", "corebank-cli",
                null);
        keycloak.has(login, unknown);

        service.collect(SOURCE);

        assertThat(trail.records()).extracting(AuditRecord::envelope).containsExactly(
                new EventEnvelope(login.id(), "IdentityUserEvent", 1, "keycloak:corebank/events",
                        login.occurredAt(), login.id().toString(), login.actorId()),
                new EventEnvelope(unknown.id(), "IdentityUserEvent", 1, "keycloak:corebank/events",
                        START, unknown.id().toString(), "unknown"));
    }

    /** They move the position on all the same, so a quiet night of service tokens is not read again every minute. */
    @Test
    void routineTokensAreReadButNotRecorded() {
        UserEvent token = new UserEvent(UUID.randomUUID(), START, "CLIENT_LOGIN", null, "transfer-service", null);
        keycloak.has(token);

        service.collect(SOURCE);

        assertThat(trail.records()).isEmpty();
        assertThat(positions.find(SOURCE).orElseThrow().lastSeen().id()).isEqualTo(token.id());
    }

    /** An event is stored when its request ends, so one that began earlier can appear after a later one was read. */
    @Test
    void anEventStoredLate_isStillRecorded() {
        keycloak.has(login(START));
        service.collect(SOURCE);
        UserEvent late = login(START.minus(OVERLAP).plusSeconds(1));
        keycloak.has(late);

        service.collect(SOURCE);

        assertThat(recordedIds()).contains(late.id());
    }

    @Test
    void whenTheLastEventIsGone_theTrailSaysFromWhenToWhen_once() {
        UserEvent last = login(START);
        keycloak.has(last);
        service.collect(SOURCE);
        clock.advance(MINUTE);
        keycloak.isMadeAnew();
        UserEvent first = login(clock.instant());
        keycloak.has(first);

        assertThat(service.collect(SOURCE)).as("Keycloak records again, so the job does not fail").isTrue();
        service.collect(SOURCE);

        assertThat(messages.missing).containsExactly(
                new MissingEvents(SOURCE, Reason.EVENTS_GONE, START, clock.instant()));
        assertThat(recordedIds()).contains(last.id(), first.id()).hasSize(3);
        EventEnvelope gap = trail.records().get(1).envelope();
        assertThat(gap.eventType()).isEqualTo("IdentityEventsMissing");
        assertThat(gap.actorUserId()).isEqualTo("system:identity-events");
    }

    /** Also if the lost list is still empty: nothing has to happen in Keycloak for the loss to be noticed. */
    @Test
    void anEmptiedList_isNoticedAtOnce_andNotReportedAgain() {
        keycloak.has(login(START));
        service.collect(SOURCE);
        keycloak.isMadeAnew();

        service.collect(SOURCE);
        service.collect(SOURCE);

        assertThat(messages.missing).hasSize(1);
    }

    @Test
    void anEventTheIdentityProviderLetExpire_isNoGap() {
        UserEvent last = login(START);
        keycloak.has(last);
        service.collect(SOURCE);
        clock.advance(KEPT_FOR.minusDays(1));
        service.collect(SOURCE);
        clock.advance(Duration.ofDays(2));
        keycloak.loses(last);

        service.collect(SOURCE);

        assertThat(messages.missing).isEmpty();
    }

    @Test
    void ifNobodyReadForLongerThanEventsAreKept_theTimeBetweenIsMissing() {
        keycloak.has(login(START));
        service.collect(SOURCE);
        clock.advance(KEPT_FOR.plusDays(3));

        service.collect(SOURCE);
        service.collect(SOURCE);

        assertThat(messages.missing).containsExactly(
                new MissingEvents(SOURCE, Reason.EXPIRED, START, START.plusSeconds(Duration.ofDays(3).toSeconds())));
    }

    @Test
    void whileRecordingIsOff_theCollectionFails_andTheGapIsOnRecordFromBothSides() {
        keycloak.has(login(START));
        service.collect(SOURCE);
        clock.advance(MINUTE);
        UserEvent before = login(clock.instant());
        keycloak.has(before);
        keycloak.records(false);

        assertThat(service.collect(SOURCE)).isFalse();
        clock.advance(MINUTE);
        assertThat(service.collect(SOURCE)).isFalse();
        assertThat(recordedIds()).as("what was recorded before the switch is not lost").contains(before.id());
        clock.advance(MINUTE);
        keycloak.records(true);
        assertThat(service.collect(SOURCE)).isTrue();
        assertThat(service.collect(SOURCE)).isTrue();

        assertThat(messages.missing).containsExactly(
                new MissingEvents(SOURCE, Reason.RECORDING_OFF, START, null),
                new MissingEvents(SOURCE, Reason.RECORDING_OFF, START, clock.instant()));
        assertThat(recordedIds()).doesNotHaveDuplicates().hasSize(4);
    }

    /** Reading on from there would skip some of them unseen. */
    @Test
    void moreEventsAtOneMomentThanAPageHolds_failTheRun() {
        keycloak.has(login(START), login(START), login(START), login(START));

        assertThatThrownBy(() -> service.collect(SOURCE)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void impossibleRulesAreRefused() {
        assertThatThrownBy(() -> new IdentityEventRules(0, OVERLAP, KEPT_FOR))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IdentityEventRules(PAGE_SIZE, KEPT_FOR, KEPT_FOR))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private List<UUID> recordedIds() {
        return trail.records().stream().map(record -> record.envelope().eventId()).toList();
    }

    private static UserEvent login(Instant at) {
        return new UserEvent(UUID.randomUUID(), at, "LOGIN", null, "corebank-panel",
                "a1000000-0000-4000-8000-000000000008");
    }

    private static final class Positions implements CollectionPositions {

        private final Map<IdentityEventSource, CollectionPosition> bySource =
                new EnumMap<>(IdentityEventSource.class);

        @Override
        public Optional<CollectionPosition> find(IdentityEventSource source) {
            return Optional.ofNullable(bySource.get(source));
        }

        @Override
        public void save(CollectionPosition position) {
            bySource.put(position.source(), position);
        }
    }

    private static final class Messages implements IdentityEventMessages {

        private final List<MissingEvents> missing = new ArrayList<>();

        @Override
        public String messageOf(EventEnvelope envelope, IdentityEvent event) {
            return event.toString();
        }

        @Override
        public String messageOf(EventEnvelope envelope, MissingEvents gap) {
            missing.add(gap);
            return gap.toString();
        }
    }

    private static final class MovingClock extends Clock {

        private Instant now = START;

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
