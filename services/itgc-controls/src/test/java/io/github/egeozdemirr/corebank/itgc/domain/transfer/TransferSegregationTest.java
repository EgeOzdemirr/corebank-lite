package io.github.egeozdemirr.corebank.itgc.domain.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.UntestedEvents;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision.Kind;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TransferSegregationTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    @Test
    void twoPeople_orATransferNobodyHasToCheck_areNoFinding() {
        Examination examination = examine(decision(Kind.TRANSFER, "ayse", "can"), decision(Kind.TRANSFER, "ayse", null),
                decision(Kind.REVERSAL, "ayse", "can"));

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.population().size()).isEqualTo(3);
    }

    @Test
    void whoeverChecksTheirOwnRequest_isAFinding() {
        TransferDecision transfer = decision(Kind.TRANSFER, "ayse", "ayse");
        TransferDecision reversal = decision(Kind.REVERSAL, "can", "can");

        assertThat(examine(transfer, reversal).findings()).containsExactly(
                new Finding(TransferDecision.SAME_PERSON, transfer.subject(), "ayse"),
                new Finding(TransferDecision.SAME_PERSON_REVERSED, reversal.subject(), "can"));
    }

    /** Every reversal needs a second person, so nobody is no answer. */
    @Test
    void aReversalNobodyChecked_isAFinding() {
        assertThat(examine(decision(Kind.REVERSAL, "ayse", null)).findings()).extracting(Finding::code)
                .containsExactly(TransferDecision.NOBODY_CHECKED);
    }

    /** ISA 530: an item that cannot be tested counts as a deviation. */
    @Test
    void eventsNobodyCouldTest_areInThePopulationAndAFinding() {
        UntestedEvents deleted = new EventPosition(EventSource.TRANSFERS, "topic", 1, 7, NOW).missingSince(4);

        Examination examination = TransferSegregation.examine(List.of(), List.of(deleted));

        assertThat(examination.population().items()).singleElement()
                .satisfies(item -> assertThat(item.facts()).containsEntry("events", "3"));
        assertThat(examination.findings()).singleElement().satisfies(finding -> {
            assertThat(finding.code()).isEqualTo(UntestedEvents.NOT_TESTED);
            assertThat(finding.subject().name()).isEqualTo("topic/1 offsets 4 to 6");
            assertThat(finding.matter()).isEqualTo("DELETED_UNREAD");
        });
    }

    private static Examination examine(TransferDecision... decisions) {
        return TransferSegregation.examine(List.of(decisions), List.of());
    }

    private static TransferDecision decision(Kind kind, String requestedBy, String checkedBy) {
        return new TransferDecision(UUID.randomUUID(), kind, UUID.randomUUID(), NOW, requestedBy,
                Optional.ofNullable(checkedBy));
    }
}
