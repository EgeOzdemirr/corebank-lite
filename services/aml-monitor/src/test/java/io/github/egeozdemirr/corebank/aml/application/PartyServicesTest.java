package io.github.egeozdemirr.corebank.aml.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertPartyState;
import io.github.egeozdemirr.corebank.aml.domain.party.Iban;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyHold;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.party.TransferParties;
import io.github.egeozdemirr.corebank.aml.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

class PartyServicesTest {

    private static final Instant START = Instant.parse("2026-12-18T08:00:00Z");
    private static final Duration HOLD = Duration.ofHours(48);
    private static final int BATCH = 10;

    private final MutableClock clock = new MutableClock(START);
    private final InMemoryParties parties = new InMemoryParties();
    private final HoldPartiesService holdService = new HoldPartiesService(parties, new InMemoryProcessedEvents(),
            clock);
    private final KeepAlertPartiesService keepService = new KeepAlertPartiesService(parties, parties,
            new PartyHold(HOLD, Duration.ofHours(12)), clock);
    private final ErasePartiesService eraseService = new ErasePartiesService(parties, clock);

    @Test
    void aRedeliveredEvent_orATransferHeldAlready_holdsNothingAgain() {
        TransferParties transfer = transfer();
        EventId eventId = new EventId(UUID.randomUUID());

        assertThat(holdService.hold(eventId, transfer)).isTrue();
        assertThat(holdService.hold(eventId, transfer)).isFalse();
        assertThat(holdService.hold(new EventId(UUID.randomUUID()), transfer)).isFalse();
        assertThat(parties.held).containsOnlyKeys(transfer.transferId());
    }

    @Test
    void onlyAlertedTransfersAreKept_andEveryHeldRowIsReleasedAfterTheHold() {
        TransferParties alerted = held(transfer());
        TransferParties notAlerted = held(transfer());
        parties.alert(alerted.transferId(), START);

        assertThat(keepService.keepAlerted(BATCH)).isOne();
        assertThat(keepService.keepAlerted(BATCH)).isZero();
        assertThat(parties.kept).containsOnlyKeys(alerted.transferId());
        assertThat(keepService.releaseExpired(BATCH)).isZero();
        assertThat(keepService.countOverdue()).isZero();

        clock.advance(HOLD.plusSeconds(1));

        assertThat(keepService.countOverdue()).isEqualTo(2);
        assertThat(keepService.releaseExpired(BATCH)).isEqualTo(2);
        assertThat(parties.held).isEmpty();
        assertThat(parties.kept.get(alerted.transferId()).state()).isEqualTo(AlertPartyState.KEPT);
        assertThat(parties.kept).doesNotContainKey(notAlerted.transferId());
    }

    @Test
    void partiesGoneBeforeTheirAlert_areMarkedOnce_andKeptIfTheyArriveAfterAll() {
        TransferId late = new TransferId(UUID.randomUUID());
        parties.alert(late, START);
        assertThat(keepService.markUnavailable(BATCH)).isEmpty();

        clock.advance(HOLD.plusSeconds(1));

        assertThat(keepService.markUnavailable(BATCH)).containsExactly(late);
        assertThat(keepService.markUnavailable(BATCH)).isEmpty();
        assertThat(parties.kept.get(late).state()).isEqualTo(AlertPartyState.UNAVAILABLE);

        held(new TransferParties(late, START, iban("1111"), iban("2222"), new PartyName("Sentetik Geç")));
        assertThat(keepService.keepAlerted(BATCH)).isOne();
        assertThat(parties.kept.get(late).state()).isEqualTo(AlertPartyState.KEPT);
    }

    @Test
    void retention_erasesOnlyKeptPartiesWhoseTimeHasCome() {
        TransferParties due = held(transfer());
        TransferParties notDue = held(transfer());
        TransferParties noCaseYet = held(transfer());
        List.of(due, notDue, noCaseYet).forEach(transfer -> parties.alert(transfer.transferId(), START));
        keepService.keepAlerted(BATCH);
        parties.eraseAfter(due.transferId(), START.plus(Duration.ofDays(90)));
        parties.eraseAfter(notDue.transferId(), START.plus(Duration.ofDays(91)));

        clock.advance(Duration.ofDays(90));

        assertThat(eraseService.eraseDue(BATCH)).isOne();
        assertThat(parties.kept.get(due.transferId()).state()).isEqualTo(AlertPartyState.ERASED);
        assertThat(parties.kept.get(notDue.transferId()).state()).isEqualTo(AlertPartyState.KEPT);
        assertThat(parties.kept.get(noCaseYet.transferId()).state()).isEqualTo(AlertPartyState.KEPT);
    }

    private TransferParties held(TransferParties transfer) {
        holdService.hold(new EventId(UUID.randomUUID()), transfer);
        return transfer;
    }

    private static TransferParties transfer() {
        return new TransferParties(new TransferId(UUID.randomUUID()), START, iban("1111"), iban("2222"),
                new PartyName("Sentetik Alıcı"));
    }

    private static Iban iban(String lastDigits) {
        return new Iban("TR99099999000000000000" + lastDigits);
    }

    /** Both party tables, as the database keeps them. */
    private static final class InMemoryParties implements HeldParties, AlertParties {

        private final Map<TransferId, Held> held = new LinkedHashMap<>();
        private final Map<TransferId, Kept> kept = new LinkedHashMap<>();
        private final Map<TransferId, Instant> alertedAt = new LinkedHashMap<>();

        void alert(TransferId transfer, Instant recordedAt) {
            alertedAt.put(transfer, recordedAt);
        }

        void eraseAfter(TransferId transfer, Instant eraseAfter) {
            kept.computeIfPresent(transfer, (id, party) -> new Kept(party.state(), eraseAfter));
        }

        @Override
        public boolean hold(TransferParties parties, Instant recordedAt) {
            return held.putIfAbsent(parties.transferId(), new Held(parties, recordedAt)) == null;
        }

        @Override
        public List<TransferParties> ofAlertedTransfersNotKept(int limit) {
            return held.values().stream()
                    .filter(party -> alertedAt.containsKey(party.parties().transferId()))
                    .filter(party -> !kept.containsKey(party.parties().transferId())
                            || kept.get(party.parties().transferId()).state() == AlertPartyState.UNAVAILABLE)
                    .map(Held::parties).limit(limit).toList();
        }

        @Override
        public int releaseRecordedBefore(Instant cutoff, int limit) {
            List<TransferId> expired = held.values().stream().filter(party -> party.recordedAt().isBefore(cutoff))
                    .map(party -> party.parties().transferId()).limit(limit).toList();
            expired.forEach(held::remove);
            return expired.size();
        }

        @Override
        public long countRecordedBefore(Instant cutoff) {
            return held.values().stream().filter(party -> party.recordedAt().isBefore(cutoff)).count();
        }

        @Override
        public void keep(TransferParties parties, Instant keptAt) {
            kept.put(parties.transferId(), new Kept(AlertPartyState.KEPT, null));
        }

        @Override
        public List<TransferId> alertedWithoutParties(Instant alertsRecordedBefore, int limit) {
            List<TransferId> missing = new ArrayList<>();
            alertedAt.forEach((transfer, recordedAt) -> {
                if (recordedAt.isBefore(alertsRecordedBefore) && !kept.containsKey(transfer)
                        && !held.containsKey(transfer)) {
                    missing.add(transfer);
                }
            });
            return missing.stream().limit(limit).toList();
        }

        @Override
        public void markUnavailable(TransferId transfer, Instant markedAt) {
            kept.putIfAbsent(transfer, new Kept(AlertPartyState.UNAVAILABLE, null));
        }

        @Override
        public int eraseDue(Instant now, int limit) {
            List<TransferId> due = kept.entrySet().stream()
                    .filter(entry -> entry.getValue().state() == AlertPartyState.KEPT
                            && entry.getValue().eraseAfter() != null && !entry.getValue().eraseAfter().isAfter(now))
                    .map(Map.Entry::getKey).limit(limit).toList();
            due.forEach(transfer -> kept.put(transfer, new Kept(AlertPartyState.ERASED, kept.get(transfer)
                    .eraseAfter())));
            return due.size();
        }
    }

    private record Held(TransferParties parties, Instant recordedAt) {
    }

    private record Kept(AlertPartyState state, Instant eraseAfter) {
    }

    private static final class InMemoryProcessedEvents implements ProcessedEvents {

        private final Set<EventId> ids = ConcurrentHashMap.newKeySet();

        @Override
        public boolean isProcessed(EventId eventId) {
            return ids.contains(eventId);
        }

        @Override
        public void markProcessed(EventId eventId, Instant processedAt) {
            ids.add(eventId);
        }
    }
}
