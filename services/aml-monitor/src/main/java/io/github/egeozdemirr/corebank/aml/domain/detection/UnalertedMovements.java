package io.github.egeozdemirr.corebank.aml.domain.detection;

import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import java.util.List;
import java.util.stream.Stream;

/** What a rule that looks back from an account's latest transfer weighs. */
final class UnalertedMovements {

    private UnalertedMovements() {
    }

    /**
     * The remembered transfers not yet part of an alert of the rule, with the latest transfer among them once, in time
     * order: the latest may be remembered already when it is seen again, and may be older than others when it arrives
     * late.
     */
    static List<Movement> withLatest(AccountHistory before, RuleId rule, Movement latest) {
        return Stream.concat(before.unalerted(rule).stream().filter(earlier -> !earlier.equals(latest)),
                        Stream.of(latest))
                .sorted(AccountActivity.CHRONOLOGICAL)
                .toList();
    }
}
