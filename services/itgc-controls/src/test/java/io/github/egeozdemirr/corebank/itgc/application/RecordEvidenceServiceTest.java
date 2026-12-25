package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.UntestedEvents;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RecordEvidenceServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    private final InMemoryLedger ledger = new InMemoryLedger();
    private final InMemoryDecisions decisions = new InMemoryDecisions();
    private final InMemorySteps steps = new InMemorySteps();
    private final RecordEvidenceService service = new RecordEvidenceService(ledger, decisions, steps);

    @Test
    void eventsInOrder_leaveNothingUntested() {
        service.record(at(0), decision());
        service.record(at(1), decision());

        assertThat(decisions.all()).hasSize(2);
        assertThat(ledger.untested(EventSource.TRANSFERS)).isEmpty();
    }

    /** Kafka deleted them before the first start, or during a long standstill. */
    @Test
    void skippedOffsets_areUntestedEvents() {
        service.record(at(3), decision());
        service.record(at(6), decision());

        assertThat(ledger.untested(EventSource.TRANSFERS))
                .containsExactly(at(3).missingSince(0), at(6).missingSince(4));
    }

    @Test
    void anEventDeliveredAgain_isNoGap() {
        service.record(at(0), decision());
        service.record(at(1), decision());
        service.record(at(0), decision());
        service.record(at(1), decision());
        service.record(at(2), decision());

        assertThat(ledger.untested(EventSource.TRANSFERS)).isEmpty();
    }

    @Test
    void anUnreadableEvent_isUntested_andTheNextOneIsNoGap() {
        service.recordUnreadable(at(0));
        service.record(at(1), decision());

        assertThat(ledger.untested(EventSource.TRANSFERS)).containsExactly(at(0).unreadable());
    }

    @Test
    void theControls_testWhatIsOnRecord() {
        service.recordUnreadable(at(0));
        TransferSegregationControl transfers = new TransferSegregationControl(source -> { }, ledger, decisions);
        CaseClosureControl cases = new CaseClosureControl(source -> { }, ledger, steps);

        assertThat(transfers.definition().id()).hasToString("ITGC-APP-01");
        assertThat(transfers.examine().findings()).extracting(Finding::code)
                .containsExactly(UntestedEvents.NOT_TESTED);
        assertThat(cases.definition().id()).hasToString("ITGC-APP-02");
        assertThat(cases.examine().findings()).as("the other source's events").isEmpty();
    }

    /** What is not read yet might be the breach. */
    @Test
    void aControlWhoseEventsAreNotRead_givesNoVerdict() {
        EventReading behind = source -> {
            throw new SourceUnavailableException(UnavailableReason.EVENTS_NOT_READ);
        };

        assertThatThrownBy(new TransferSegregationControl(behind, ledger, decisions)::examine)
                .isInstanceOf(SourceUnavailableException.class);
        assertThatThrownBy(new CaseClosureControl(behind, ledger, steps)::examine)
                .isInstanceOf(SourceUnavailableException.class);
    }

    private static EventPosition at(long offset) {
        return new EventPosition(EventSource.TRANSFERS, "topic", 0, offset, NOW);
    }

    private static TransferDecision decision() {
        return new TransferDecision(UUID.randomUUID(), TransferDecision.Kind.TRANSFER, UUID.randomUUID(), NOW, "maker",
                Optional.of("checker"));
    }

    private static final class InMemoryLedger implements EventLedger {

        private final SequencedMap<String, Long> next = new LinkedHashMap<>();
        private final List<UntestedEvents> untested = new ArrayList<>();

        @Override
        public long nextOffset(EventPosition position) {
            return next.getOrDefault(place(position), 0L);
        }

        @Override
        public void moveBehind(EventPosition position) {
            next.put(place(position), position.offset() + 1);
        }

        @Override
        public void addUntested(UntestedEvents events) {
            untested.add(events);
        }

        @Override
        public List<UntestedEvents> untested(EventSource source) {
            return untested.stream().filter(events -> events.last().source() == source).toList();
        }

        private static String place(EventPosition position) {
            return position.topic() + "/" + position.partition();
        }
    }

    private static final class InMemoryDecisions implements TransferDecisions {

        private final List<TransferDecision> decisions = new ArrayList<>();

        @Override
        public void add(TransferDecision decision) {
            decisions.add(decision);
        }

        @Override
        public List<TransferDecision> all() {
            return List.copyOf(decisions);
        }
    }

    private static final class InMemorySteps implements CaseSteps {

        private final List<CaseStep> steps = new ArrayList<>();

        @Override
        public void add(CaseStep step) {
            steps.add(step);
        }

        @Override
        public List<CaseStep> all() {
            return List.copyOf(steps);
        }
    }
}
