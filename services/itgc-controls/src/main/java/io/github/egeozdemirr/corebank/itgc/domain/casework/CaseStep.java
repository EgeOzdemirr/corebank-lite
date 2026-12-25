package io.github.egeozdemirr.corebank.itgc.domain.casework;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * One step of a case, by ids and codes only.
 *
 * @param number a case's steps are numbered from one without gaps
 * @param actor  who took the step
 */
public record CaseStep(UUID eventId, UUID caseId, int number, CaseAction action, Instant happenedAt, String actor,
                       CaseRoles roles, CaseConclusion conclusion) {

    public CaseStep {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(happenedAt, "happenedAt");
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(roles, "roles");
        Objects.requireNonNull(conclusion, "conclusion");
    }

    public Optional<String> reasonCode() {
        return conclusion.reasonCode();
    }

    /** Who has which part in the case after the step. */
    public record CaseRoles(Optional<String> assignedTo, Optional<String> proposedBy, Optional<String> closedBy) {

        public CaseRoles {
            Objects.requireNonNull(assignedTo, "assignedTo");
            Objects.requireNonNull(proposedBy, "proposedBy");
            Objects.requireNonNull(closedBy, "closedBy");
        }
    }

    /**
     * What the case concluded so far and why.
     *
     * @param outcome    as proposed; empty while no closure waits or is approved
     * @param reasonCode why the closure was proposed, approved or sent back; empty for other steps
     */
    public record CaseConclusion(Optional<CaseOutcome> outcome, Optional<String> reasonCode) {

        public static final CaseConclusion NONE = new CaseConclusion(Optional.empty(), Optional.empty());

        public CaseConclusion {
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(reasonCode, "reasonCode");
        }
    }
}
