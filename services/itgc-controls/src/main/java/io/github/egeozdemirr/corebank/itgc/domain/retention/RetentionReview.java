package io.github.egeozdemirr.corebank.itgc.domain.retention;

import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventExamination;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.UntestedEvents;
import io.github.egeozdemirr.corebank.itgc.domain.retention.Retained.Decision;
import io.github.egeozdemirr.corebank.itgc.domain.retention.Retained.Judgement;
import io.github.egeozdemirr.corebank.itgc.domain.retention.Retained.Key;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Everything whose period has ended was deleted, in time, and nothing earlier or without a decision. The period is
 * calculated from the decision's own event, never from what the deletion says about itself.
 */
public final class RetentionReview {

    private static final Set<RetainedItem> OF_A_CASE =
            Set.of(RetainedItem.CASE_RECORD, RetainedItem.NOTES_KEY, RetainedItem.PARTIES_KEY);

    private final List<CaseStep> steps;
    private final List<AlertTriage> triage;
    private final List<Deletion> deletions;

    public RetentionReview(List<CaseStep> steps, List<AlertTriage> triage, List<Deletion> deletions) {
        this.steps = List.copyOf(steps);
        this.triage = List.copyOf(triage);
        this.deletions = List.copyOf(deletions);
    }

    public Examination examine(RetentionPolicy policy, Instant now, List<UntestedEvents> untested) {
        Judgement ofCases = new Judgement(policy, now, first(steps.stream().map(CaseStep::happenedAt)));
        Judgement ofAlerts = new Judgement(policy, now, first(triage.stream().map(AlertTriage::dismissedAt)));
        Function<Retained, Judgement> judgements =
                retained -> retained.key().item() == RetainedItem.DISMISSAL_RECORD ? ofAlerts : ofCases;
        List<Retained> population = population();
        return EventExamination.of(
                population.stream().map(retained -> retained.asTested(judgements.apply(retained))).toList(),
                population.stream().flatMap(retained -> retained.breach(judgements.apply(retained)).stream()).toList(),
                untested);
    }

    private List<Retained> population() {
        SequencedMap<Key, Decision> decided = decisions();
        Map<Key, Deletion> deleted = deletions.stream().collect(Collectors.toMap(
                deletion -> new Key(deletion.item(), deletion.subjectId()), Function.identity(),
                BinaryOperator.minBy(Comparator.comparing(Deletion::deletedAt))));
        Set<Key> all = new LinkedHashSet<>(decided.keySet());
        all.addAll(deleted.keySet());
        return all.stream().map(key -> new Retained(key, Optional.ofNullable(decided.get(key)),
                Optional.ofNullable(deleted.get(key)))).toList();
    }

    private SequencedMap<Key, Decision> decisions() {
        SequencedMap<Key, Decision> decided = new LinkedHashMap<>();
        steps.stream().filter(step -> step.action() == CaseAction.CLOSED).forEach(closing -> OF_A_CASE.forEach(item ->
                decided.put(new Key(item, closing.caseId()),
                        new Decision(closing.happenedAt(), closing.conclusion().outcome()))));
        triage.forEach(alert -> alert.finalDismissal().ifPresent(dismissal ->
                decided.put(new Key(RetainedItem.DISMISSAL_RECORD, alert.alertId()), dismissal)));
        return decided;
    }

    private static Optional<Instant> first(Stream<Instant> times) {
        return times.min(Comparator.naturalOrder());
    }
}
