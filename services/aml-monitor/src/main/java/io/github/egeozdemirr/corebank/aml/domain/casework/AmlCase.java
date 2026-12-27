package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.github.egeozdemirr.corebank.aml.domain.staff.DataReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The investigation of one customer: alerts on any of their accounts (ADR-0032). It keeps the account of the alert it
 * was opened with; the customer is known once that account's opening has arrived, and until then it takes alerts on
 * that account only. An analyst opens it, one takes it on and proposes an outcome, and a supervisor who never worked on
 * it approves the closure or sends it back. While a closure waits, people add nothing: what the supervisor approves is
 * what the analyst concluded about. Only repeats of a match the case already examines still join it.
 *
 * @param version       the number of the latest step
 * @param lastStaffStep the number of the latest step a person took; a repeat that joins by itself does not count
 */
public record AmlCase(CaseId id, AccountId account, Optional<CustomerId> customer, CaseStatus status, int version,
                      int lastStaffStep, StaffAction opened, Set<StaffId> analysts, Optional<StaffId> assignee,
                      Optional<ClosureProposal> proposal, Optional<StaffAction> closed) {

    public AmlCase {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(customer, "customer");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(opened, "opened");
        analysts = Set.copyOf(analysts);
        Objects.requireNonNull(assignee, "assignee");
        Objects.requireNonNull(proposal, "proposal");
        Objects.requireNonNull(closed, "closed");
        boolean proposed = status == CaseStatus.PENDING_CLOSURE || status == CaseStatus.CLOSED;
        if (assignee.isPresent() == (status == CaseStatus.OPEN) || proposal.isPresent() != proposed
                || closed.isPresent() != (status == CaseStatus.CLOSED)) {
            throw new IllegalArgumentException("A case's people and proposal must fit its status " + status);
        }
        if (lastStaffStep < CaseStep.FIRST || lastStaffStep > version) {
            throw new IllegalArgumentException("A person's latest step is one of the case's steps");
        }
    }

    public static CaseChange open(CaseId id, AccountId account, Optional<CustomerId> customer, List<AlertId> alerts,
                                  StaffAction by) {
        AmlCase opened = new AmlCase(id, account, customer, CaseStatus.OPEN, CaseStep.FIRST,
                CaseStep.FIRST, by,
                Set.of(by.by()), Optional.empty(), Optional.empty(), Optional.empty());
        return new CaseChange(opened, step(CaseStep.FIRST, CaseAction.OPENED, by, alerts, Optional.empty()));
    }

    /** An analyst adds alerts on an account of the case's customer. */
    public CaseChange addAlerts(AccountId on, Optional<CustomerId> holder, List<AlertId> alerts, StaffAction by) {
        requireWorkedOn();
        if (!account.equals(on) && (customer.isEmpty() || !customer.equals(holder))) {
            throw CaseRefusedException.otherCustomer();
        }
        return work(CaseAction.ALERTS_ADDED, alerts, by);
    }

    /**
     * Repeats of a sanctions match join the case that already examines it, even while its closure waits: a customer who
     * is paid every day could otherwise never have a case closed.
     */
    public CaseChange collectRepeats(List<AlertId> alerts, Instant at) {
        if (status == CaseStatus.CLOSED) {
            throw CaseRefusedException.notWorkedOn(status);
        }
        int next = version + 1;
        return new CaseChange(new AmlCase(id, account, customer, status, next, lastStaffStep, opened, analysts,
                assignee, proposal, closed),
                new CaseStep(new CaseStepId(UUID.randomUUID()), next, CaseAction.REPEATS_COLLECTED,
                        ActorId.CASE_COLLECTION, at, alerts, Optional.empty()));
    }

    /** An analyst takes the case on, or over from the one who has it. */
    public CaseChange assignTo(StaffAction analyst) {
        requireWorkedOn();
        if (assignee.filter(analyst.by()::equals).isPresent()) {
            throw CaseRefusedException.alreadyAssigned();
        }
        return change(CaseStatus.UNDER_REVIEW, Optional.of(analyst.by()), Optional.empty(),
                step(version + 1, CaseAction.ASSIGNED, analyst, List.of(), Optional.empty()));
    }

    public CaseChange addNote(StaffAction by) {
        requireWorkedOn();
        return work(CaseAction.NOTE_ADDED, List.of(), by);
    }

    public CaseChange proposeClosure(ClosureProposal proposed) {
        if (status != CaseStatus.UNDER_REVIEW) {
            throw CaseRefusedException.notUnderReview();
        }
        if (assignee.filter(proposed.proposed().by()::equals).isEmpty()) {
            throw CaseRefusedException.notAssignee();
        }
        return change(CaseStatus.PENDING_CLOSURE, assignee, Optional.of(proposed), step(version + 1,
                CaseAction.CLOSURE_PROPOSED, proposed.proposed(), List.of(), Optional.of(proposed.reason())));
    }

    /**
     * @param reviewedVersion the version the supervisor looked at; a later proposal is another decision, repeats that
     *                        joined since are not
     * @param undecided       what waits in the queue on the customer's accounts; the case closes only if nothing does
     */
    public CaseChange approveClosure(int reviewedVersion, UndecidedAlerts undecided, StaffAction supervisor) {
        requireDecidableBy(supervisor.by(), reviewedVersion);
        if (undecided.total() > 0) {
            throw new UndecidedAlertsException(undecided);
        }
        int next = version + 1;
        return new CaseChange(new AmlCase(id, account, customer, CaseStatus.CLOSED, next, next, opened, analysts,
                assignee, proposal, Optional.of(supervisor)),
                step(next, CaseAction.CLOSED, supervisor, List.of(), proposal.map(ClosureProposal::reason)));
    }

    /** @param reviewedVersion the version the supervisor looked at */
    public CaseChange returnToReview(int reviewedVersion, ReturnReason reason, StaffAction supervisor) {
        requireDecidableBy(supervisor.by(), reviewedVersion);
        return change(CaseStatus.UNDER_REVIEW, assignee, Optional.empty(), step(version + 1,
                CaseAction.CLOSURE_RETURNED, supervisor, List.of(), Optional.of(reason)));
    }

    /** Whether the analyst is working on it now; a closed case is in nobody's hands. */
    public boolean isInHandsOf(StaffId analyst) {
        return status != CaseStatus.CLOSED && assignee.filter(analyst::equals).isPresent();
    }

    /** What the case protects is opened by the analyst who has it, or by who oversees cases. */
    public void requireOpenableBy(DataReader reader) {
        if (!reader.oversees() && assignee.filter(reader.staff()::equals).isEmpty()) {
            throw CaseRefusedException.notReadable();
        }
    }

    private void requireWorkedOn() {
        if (!status.isWorkedOn()) {
            throw CaseRefusedException.notWorkedOn(status);
        }
    }

    private void requireDecidableBy(StaffId supervisor, int reviewedVersion) {
        if (status != CaseStatus.PENDING_CLOSURE) {
            throw CaseRefusedException.noClosureProposed();
        }
        if (analysts.contains(supervisor)) {
            throw CaseRefusedException.ownWork();
        }
        if (reviewedVersion < lastStaffStep || reviewedVersion > version) {
            throw CaseRefusedException.changedMeanwhile();
        }
    }

    private CaseChange work(CaseAction action, List<AlertId> alerts, StaffAction by) {
        return change(status, assignee, proposal, step(version + 1, action, by, alerts, Optional.empty()));
    }

    private CaseChange change(CaseStatus next, Optional<StaffId> nextAssignee, Optional<ClosureProposal> nextProposal,
                              CaseStep step) {
        Set<StaffId> workedOnBy = new HashSet<>(analysts);
        if (step.action().isAnalystWork()) {
            workedOnBy.add(new StaffId(step.actor().value()));
        }
        return new CaseChange(new AmlCase(id, account, customer, next, step.number(), step.number(), opened,
                workedOnBy, nextAssignee, nextProposal, closed), step);
    }

    private static CaseStep step(int number, CaseAction action, StaffAction by, List<AlertId> alerts,
                                 Optional<CaseReason> reason) {
        return new CaseStep(new CaseStepId(UUID.randomUUID()), number, action, ActorId.of(by.by()), by.at(), alerts,
                reason);
    }
}
