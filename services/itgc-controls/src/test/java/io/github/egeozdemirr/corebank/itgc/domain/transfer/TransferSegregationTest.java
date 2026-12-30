package io.github.egeozdemirr.corebank.itgc.domain.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.UntestedEvents;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision.Approval;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision.Kind;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TransferSegregationTest {

    private static final Approval NOT_NEEDED = new Approval(Optional.of(false), Optional.of(1));
    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");

    @Test
    void twoPeople_orATransferNobodyHasToCheck_areNoFinding() {
        Examination examination = examine(decision(Kind.TRANSFER, "ayse", "can"), unchecked(NOW, NOT_NEEDED),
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

    @Test
    void aTransferThatNeededACheckerAndHadNone_isAFinding() {
        TransferDecision unchecked = unchecked(NOW, new Approval(Optional.of(true), Optional.of(1)));

        Examination examination = examine(unchecked, unchecked(NOW, NOT_NEEDED));

        assertThat(examination.findings()).containsExactly(
                new Finding("TRANSFER_WITHOUT_REQUIRED_CHECKER", unchecked.subject(), "ayse"));
        assertThat(examination.unavailableTests()).isEmpty();
    }

    /** An older event does not say whether a check was needed, and a missing answer is not a no. */
    @Test
    void anEventThatDoesNotSay_leavesTheTestWithoutAnAnswer() {
        Examination examination = examine(unchecked(NOW, Approval.NOT_SAID), unchecked(NOW.plusSeconds(1), NOT_NEEDED));

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.unavailableTests()).containsExactly(new UnavailableTest(
                "TRANSFER_WITHOUT_REQUIRED_CHECKER", UnavailableReason.NOT_PUBLISHED_YET, Optional.of(NOW)));
        assertThat(examination.within(periodFrom(NOW)).unavailableTests()).hasSize(1);
        assertThat(examination.within(periodFrom(NOW.plus(Duration.ofDays(1)))).unavailableTests())
                .as("only events from before the period are open, and the period has none")
                .extracting(UnavailableTest::reason).containsExactly(UnavailableReason.NOTHING_TO_TEST);
    }

    /** With a checker there is nothing left to ask. */
    @Test
    void anOlderEventWithAChecker_isTestedInFull() {
        TransferDecision checked = new TransferDecision(UUID.randomUUID(), Kind.TRANSFER, UUID.randomUUID(), NOW,
                "ayse", Optional.of("can"), Approval.NOT_SAID);

        assertThat(examine(checked).unavailableTests()).isEmpty();
    }

    /** Once others said it, an event that does not is the publisher's fault, and somebody has to look. */
    @Test
    void anAnswerThatDisappears_callsForAction() {
        assertThat(examine(unchecked(NOW, NOT_NEEDED), unchecked(NOW.plusSeconds(1), Approval.NOT_SAID))
                .unavailableTests()).singleElement().satisfies(test -> {
                    assertThat(test.reason()).isEqualTo(UnavailableReason.NOT_RECORDED);
                    assertThat(test.reason().callsForAction()).isTrue();
                });
        assertThat(UnavailableReason.NOT_PUBLISHED_YET.callsForAction()).isFalse();
    }

    @Test
    void theReport_saysByWhichPolicyTransfersWereJudged() {
        Examination examination = examine(decision(Kind.TRANSFER, "ayse", "can"), unchecked(NOW, NOT_NEEDED),
                unchecked(NOW, Approval.NOT_SAID), decision(Kind.REVERSAL, "ayse", "can"));

        assertThat(examination.evidence()).extracting(EvidenceLine::kind).containsOnly("APPROVAL_POLICY");
        assertThat(examination.evidence()).extracting(line -> line.item().subject().id(), line -> line.item().facts())
                .containsExactly(
                        tuple("none", Map.of("transfers", "1", "needingApproval", "0", "uncheckedAndNotSaid", "1")),
                        tuple("v1", Map.of("transfers", "2", "needingApproval", "1", "uncheckedAndNotSaid", "0")));
    }

    private static AuditPeriod periodFrom(Instant start) {
        return new AuditPeriod(1, LocalDate.ofInstant(start, ZoneOffset.UTC), ZoneOffset.UTC, "a test");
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
                Optional.ofNullable(checkedBy), new Approval(Optional.of(checkedBy != null), Optional.of(1)));
    }

    private static TransferDecision unchecked(Instant at, Approval approval) {
        return new TransferDecision(UUID.randomUUID(), Kind.TRANSFER, UUID.randomUUID(), at, "ayse", Optional.empty(),
                approval);
    }
}
