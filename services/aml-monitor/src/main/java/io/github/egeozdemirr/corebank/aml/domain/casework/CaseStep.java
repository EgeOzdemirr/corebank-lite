package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One entry of a case's record (ADR-0032): what was done, by whom and when, and the codes of a decision. Steps are
 * numbered from one without gaps and never change. A step's note is kept apart, encrypted.
 */
public record CaseStep(CaseStepId id, int number, CaseAction action, ActorId actor, Instant at, List<AlertId> alerts,
                       Optional<CaseReason> reason) {

    static final int FIRST = 1;

    public CaseStep {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(at, "at");
        alerts = List.copyOf(alerts);
        Objects.requireNonNull(reason, "reason");
        if (number < FIRST) {
            throw new IllegalArgumentException("a case's steps are numbered from one");
        }
    }
}
