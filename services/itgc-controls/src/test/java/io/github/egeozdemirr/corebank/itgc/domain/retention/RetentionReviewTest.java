package io.github.egeozdemirr.corebank.itgc.domain.retention;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep.CaseConclusion;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep.CaseRoles;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.retention.AlertTriage.Verdict;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class RetentionReviewTest {

    private static final Duration EIGHT_YEARS = Duration.ofDays(2922);
    private static final Duration NINETY_DAYS = Duration.ofDays(90);
    private static final Duration GRACE = Duration.ofDays(2);
    private static final Duration MOMENT = Duration.ofSeconds(1);
    private static final RetentionPolicy POLICY = new RetentionPolicy(EIGHT_YEARS, NINETY_DAYS, GRACE);
    private static final Instant DECIDED = Instant.parse("2026-12-20T12:00:00Z");
    private static final UUID CASE = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID ALERT = UUID.fromString("55555555-5555-4555-8555-555555555555");

    @Test
    void whatIsStillKeptForItsPeriod_isNoFinding() {
        Examination examination = examine(DECIDED.plus(NINETY_DAYS), closed(CaseOutcome.FALSE_POSITIVE),
                dismissed(false));

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.population().size()).as("record, two keys and the dismissal").isEqualTo(4);
    }

    @Test
    void theGrace_isTheLastMomentOfADeletion() {
        Instant deadline = DECIDED.plus(NINETY_DAYS).plus(GRACE);

        assertThat(codes(examine(deadline, closed(CaseOutcome.FALSE_POSITIVE)))).isEmpty();
        assertThat(codes(examine(deadline.plus(MOMENT), closed(CaseOutcome.FALSE_POSITIVE))))
                .containsExactly("NOT_DELETED_IN_TIME PARTIES_KEY:" + CASE);
    }

    /** Only a false positive's parties go after 90 days. */
    @ParameterizedTest
    @EnumSource(value = CaseOutcome.class, names = "FALSE_POSITIVE", mode = EnumSource.Mode.EXCLUDE)
    void everyOtherOutcome_keepsThePartiesAsLongAsTheRecord(CaseOutcome outcome) {
        Instant afterNinetyDays = DECIDED.plus(NINETY_DAYS).plus(GRACE).plus(MOMENT);

        assertThat(codes(examine(afterNinetyDays, closed(outcome)))).isEmpty();
        assertThat(codes(examine(afterNinetyDays, closed(outcome),
                deleted(RetainedItem.PARTIES_KEY, CASE, afterNinetyDays))))
                .containsExactly("DELETED_EARLY PARTIES_KEY:" + CASE);
    }

    @Test
    void nothingDeletedAfterEightYears_isAFindingForEachThing() {
        assertThat(codes(examine(DECIDED.plus(EIGHT_YEARS).plus(GRACE).plus(MOMENT),
                closed(CaseOutcome.STR_DRAFTED), dismissed(false)))).containsExactlyInAnyOrder(
                        "NOT_DELETED_IN_TIME CASE_RECORD:" + CASE, "NOT_DELETED_IN_TIME NOTES_KEY:" + CASE,
                        "NOT_DELETED_IN_TIME PARTIES_KEY:" + CASE, "NOT_DELETED_IN_TIME DISMISSAL_RECORD:" + ALERT);
    }

    /** At its time and until the grace has passed; a moment before is early, a moment after is late, for good. */
    @ParameterizedTest
    @CsvSource({"PT-1S, DELETED_EARLY", "PT0S, ", "PT48H, ", "PT48H1S, DELETED_LATE"})
    void aDeletion_isJudgedByWhenItHappened(Duration afterDue, String code) {
        Instant deletedAt = DECIDED.plus(EIGHT_YEARS).plus(afterDue);

        List<String> codes = codes(examine(deletedAt.plus(EIGHT_YEARS), dismissed(false),
                deleted(RetainedItem.DISMISSAL_RECORD, ALERT, deletedAt)));

        assertThat(codes).isEqualTo(code == null ? List.of() : List.of(code + " DISMISSAL_RECORD:" + ALERT));
    }

    /** What the deletion says about its decision changes nothing: the job that deletes too early would say so too. */
    @Test
    void thePeriod_startsWithTheDecisionsOwnEvent() {
        Instant tooEarly = DECIDED.plus(NINETY_DAYS);
        Deletion claimsAnOldDecision = new Deletion(UUID.randomUUID(), RetainedItem.CASE_RECORD, CASE,
                tooEarly.minus(EIGHT_YEARS), tooEarly);

        assertThat(codes(examine(tooEarly, closed(CaseOutcome.FALSE_POSITIVE), claimsAnOldDecision)))
                .containsExactly("DELETED_EARLY CASE_RECORD:" + CASE);
    }

    @Test
    void aDeletionNobodyDecidedOn_isAFinding() {
        UUID other = UUID.randomUUID();

        assertThat(codes(examine(DECIDED.plus(MOMENT), closed(CaseOutcome.FALSE_POSITIVE),
                deleted(RetainedItem.CASE_RECORD, other, DECIDED.plus(MOMENT)))))
                .containsExactly("DELETED_WITHOUT_DECISION CASE_RECORD:" + other);
    }

    /** The decision may have been made before anything was read; nobody can tell, and that is what the finding says. */
    @Test
    void aDecisionFromBeforeTheRecordBegins_isSaidToBeUnseen() {
        UUID other = UUID.randomUUID();
        Deletion older = new Deletion(UUID.randomUUID(), RetainedItem.PARTIES_KEY, other, DECIDED.minus(MOMENT),
                DECIDED.plus(NINETY_DAYS));

        assertThat(codes(examine(DECIDED.plus(NINETY_DAYS), closed(CaseOutcome.FALSE_POSITIVE), older)))
                .containsExactly("DECISION_NOT_SEEN PARTIES_KEY:" + other);
        assertThat(codes(examine(DECIDED.plus(NINETY_DAYS), older)))
                .containsExactly("DECISION_NOT_SEEN PARTIES_KEY:" + other);
    }

    /** A sampled dismissal is final with its review, and an overturned one never. */
    @Test
    void aDismissalStartsItsPeriod_onceItIsFinal() {
        Instant reviewed = DECIDED.plus(GRACE);
        Instant overdue = DECIDED.plus(EIGHT_YEARS).plus(GRACE).plus(MOMENT);

        assertThat(codes(examine(overdue, dismissed(true)))).isEmpty();
        assertThat(codes(examine(overdue, dismissed(true), reviewed(Verdict.DISMISSAL_OVERTURNED, reviewed))))
                .isEmpty();
        assertThat(codes(examine(overdue, dismissed(true), reviewed(Verdict.DISMISSAL_UPHELD, reviewed)))).isEmpty();
        assertThat(codes(examine(overdue.plus(GRACE), dismissed(true),
                reviewed(Verdict.DISMISSAL_UPHELD, reviewed))))
                .containsExactly("NOT_DELETED_IN_TIME DISMISSAL_RECORD:" + ALERT);
    }

    /** An unknown outcome asks for the longer period, so an early destruction cannot hide behind it. */
    @Test
    void aClosureWithoutAnOutcome_keepsThePartiesForTheLongerPeriod() {
        assertThat(codes(examine(DECIDED.plus(NINETY_DAYS), closed(null),
                deleted(RetainedItem.PARTIES_KEY, CASE, DECIDED.plus(NINETY_DAYS)))))
                .containsExactly("DELETED_EARLY PARTIES_KEY:" + CASE);
    }

    @Test
    void aPeriodThatIsNone_isRefused() {
        assertThatThrownBy(() -> new RetentionPolicy(EIGHT_YEARS, Duration.ZERO, GRACE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("falsePositiveParties");
    }

    private static List<String> codes(Examination examination) {
        return examination.findings().stream().map(finding -> finding.code() + " " + finding.subject().id()).toList();
    }

    private static Examination examine(Instant now, Object... events) {
        return new RetentionReview(only(CaseStep.class, events), only(AlertTriage.class, events),
                only(Deletion.class, events)).examine(POLICY, now, List.of());
    }

    private static <T> List<T> only(Class<T> type, Object... events) {
        return Stream.of(events).filter(type::isInstance).map(type::cast).toList();
    }

    private static CaseStep closed(CaseOutcome outcome) {
        return new CaseStep(UUID.randomUUID(), CASE, 2, CaseAction.CLOSED, DECIDED, "supervisor",
                new CaseRoles(Optional.of("analyst"), Optional.of("analyst"), Optional.of("supervisor")),
                new CaseConclusion(Optional.ofNullable(outcome), Optional.of("EXPECTED_ACTIVITY")));
    }

    private static AlertTriage dismissed(boolean sampled) {
        return new AlertTriage(UUID.randomUUID(), ALERT, Verdict.DISMISSED, sampled, DECIDED, Optional.empty());
    }

    private static AlertTriage reviewed(Verdict verdict, Instant at) {
        return new AlertTriage(UUID.randomUUID(), ALERT, verdict, true, DECIDED, Optional.of(at));
    }

    private static Deletion deleted(RetainedItem item, UUID subjectId, Instant at) {
        return new Deletion(UUID.randomUUID(), item, subjectId, DECIDED, at);
    }
}
