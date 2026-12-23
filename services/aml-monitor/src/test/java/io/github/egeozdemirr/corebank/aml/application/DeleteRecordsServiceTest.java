package io.github.egeozdemirr.corebank.aml.application;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.DecidedRecord;
import io.github.egeozdemirr.corebank.aml.domain.casework.RecordDeletion;
import io.github.egeozdemirr.corebank.aml.domain.casework.RecordRetention;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The end of the records of decided alerts (ADR-0034). */
class DeleteRecordsServiceTest {

    private static final Instant NOW = Instant.parse("2034-12-24T09:00:00Z");
    private static final Duration KEPT = Duration.ofDays(2922);

    private final List<RecordDeletion> announced = new ArrayList<>();

    @Test
    void whatWasDecidedLongEnoughAgo_isDeletedAndAnnounced() {
        InMemoryRecords records = new InMemoryRecords(List.of(closed(NOW.minus(KEPT)), closed(NOW.minus(KEPT)),
                closed(NOW.minus(KEPT).plusSeconds(1))), List.of(dismissed(NOW.minus(KEPT).minusSeconds(1))));
        DeleteRecordsService service = new DeleteRecordsService(records, announced::add, new RecordRetention(KEPT),
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(service.deleteDueCases(1)).as("one batch").isEqualTo(1);
        assertThat(service.deleteDueCases(10)).isEqualTo(1);
        assertThat(service.deleteDueCases(10)).as("the third is a second too young").isZero();
        assertThat(service.deleteDueDismissals(10)).isEqualTo(1);

        assertThat(announced).hasSize(3).allSatisfy(deletion -> {
            assertThat(deletion.deletedAt()).isEqualTo(NOW);
            assertThat(deletion.decidedAt()).isBeforeOrEqualTo(NOW.minus(KEPT));
        });
        assertThat(announced.getLast().deleted()).isInstanceOf(DecidedRecord.DismissedAlert.class);
    }

    @Test
    void aPeriodThatKeepsNothing_andADeletionBeforeItsDecision_areRefused() {
        assertThatIllegalArgumentException().isThrownBy(() -> new RecordRetention(Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> new RecordDeletion(
                new DecidedRecord.ClosedCase(new CaseId(UUID.randomUUID())), account(), NOW, NOW.minusSeconds(1)));
    }

    private static RecordDeletion closed(Instant decidedAt) {
        return new RecordDeletion(new DecidedRecord.ClosedCase(new CaseId(UUID.randomUUID())), account(), decidedAt,
                NOW);
    }

    private static RecordDeletion dismissed(Instant decidedAt) {
        return new RecordDeletion(new DecidedRecord.DismissedAlert(new AlertId(UUID.randomUUID())), account(),
                decidedAt, NOW);
    }

    /** Holds each record as the deletion it will become. */
    private static final class InMemoryRecords implements DecidedRecords {

        private final List<RecordDeletion> cases;
        private final List<RecordDeletion> dismissals;

        InMemoryRecords(List<RecordDeletion> cases, List<RecordDeletion> dismissals) {
            this.cases = new ArrayList<>(cases);
            this.dismissals = new ArrayList<>(dismissals);
        }

        @Override
        public List<RecordDeletion> deleteCases(Instant closedBefore, Instant now, int limit) {
            return taken(cases, closedBefore, limit);
        }

        @Override
        public List<RecordDeletion> deleteDismissals(Instant decidedBefore, Instant now, int limit) {
            return taken(dismissals, decidedBefore, limit);
        }

        private static List<RecordDeletion> taken(List<RecordDeletion> kept, Instant decidedBefore, int limit) {
            Stream<RecordDeletion> due = kept.stream().filter(record -> !record.decidedAt().isAfter(decidedBefore));
            List<RecordDeletion> deleted = due.limit(limit).toList();
            kept.removeAll(deleted);
            return deleted;
        }
    }
}
