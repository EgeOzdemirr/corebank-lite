package io.github.egeozdemirr.corebank.itgc.domain.retention;

import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventExamination.TestedEvent;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * One thing with a retention period: the decision that started it, the deletion that ended it, or only one of the two.
 *
 * @param key      what it is, and of which case or alert
 * @param decision empty if none is on record
 * @param deletion the first one on record; empty while it is kept
 */
record Retained(Key key, Optional<Decision> decision, Optional<Deletion> deletion) {

    static final String OVERDUE = "NOT_DELETED_IN_TIME";
    static final String LATE = "DELETED_LATE";
    static final String EARLY = "DELETED_EARLY";
    static final String WITHOUT_DECISION = "DELETED_WITHOUT_DECISION";
    static final String DECISION_NOT_SEEN = "DECISION_NOT_SEEN";
    private static final String NONE = "none";

    /** What it is, and of which case or alert. */
    record Key(RetainedItem item, UUID subjectId) { }

    /** The decision a period starts with; only a case has an outcome. */
    record Decision(Instant at, Optional<CaseOutcome> outcome) {

        Decision {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(outcome, "outcome");
        }
    }

    /** What the judgement needs besides the thing itself. */
    record Judgement(RetentionPolicy policy, Instant now, Optional<Instant> firstDecisionOnRecord) { }

    /** Dated by what happened last: the deletion, or the end of the period, or the decision while it still runs. */
    TestedEvent asTested(Judgement judgement) {
        Optional<Instant> due = dueAt(judgement);
        Map<String, String> attributes = Map.of(
                "decidedAt", decision.map(made -> made.at().toString()).orElse(NONE),
                "outcome", decision.flatMap(Decision::outcome).map(CaseOutcome::name).orElse(NONE),
                "dueAt", due.map(Instant::toString).orElse(NONE),
                "deletedAt", deletion.map(made -> made.deletedAt().toString()).orElse(NONE));
        Instant date = deletion.map(Deletion::deletedAt)
                .or(() -> due.filter(end -> end.isBefore(judgement.now())))
                .or(() -> decision.map(Decision::at)).orElseThrow();
        return new TestedEvent(new ExaminedItem(subject(), attributes), date);
    }

    Optional<Finding> breach(Judgement judgement) {
        return dueAt(judgement).map(due -> breachOf(due, judgement))
                .orElseGet(() -> deletion.map(made -> undecided(made, judgement)));
    }

    private Optional<Finding> breachOf(Instant due, Judgement judgement) {
        Instant deadline = due.plus(judgement.policy().grace());
        if (deletion.isEmpty()) {
            return judgement.now().isAfter(deadline) ? Optional.of(finding(OVERDUE, due)) : Optional.empty();
        }
        Instant deletedAt = deletion.get().deletedAt();
        if (deletedAt.isBefore(due)) {
            return Optional.of(finding(EARLY, due));
        }
        return deletedAt.isAfter(deadline) ? Optional.of(finding(LATE, due)) : Optional.empty();
    }

    /**
     * A decision from before the first one on record may well have been made, but nobody can tell from the deletion's
     * own word. After it, there would be one.
     */
    private Finding undecided(Deletion made, Judgement judgement) {
        boolean before = judgement.firstDecisionOnRecord().filter(first -> !made.claimedDecidedAt().isBefore(first))
                .isEmpty();
        return new Finding(before ? DECISION_NOT_SEEN : WITHOUT_DECISION, subject(),
                "said to be decided at " + made.claimedDecidedAt());
    }

    private Optional<Instant> dueAt(Judgement judgement) {
        return decision.map(made -> judgement.policy().dueAt(key.item(), made));
    }

    private Finding finding(String code, Instant due) {
        return new Finding(code, subject(), "due at " + due);
    }

    private Subject subject() {
        return new Subject(key.item() + ":" + key.subjectId(), key.item().label() + " " + key.subjectId());
    }
}
