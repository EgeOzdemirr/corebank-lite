package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * A false match that raises no more alerts (ADR-0031, K15): an analyst proposes it with a reason, a supervisor who is
 * somebody else approves or rejects it, and an approved entry applies from its approval until its validity ends or a
 * supervisor revokes it. One supervisor may revoke, because that only brings alerts back. Every change is a new value;
 * the ones that contradict the entry's state are refused.
 */
public record WhitelistEntry(WhitelistEntryId id, WhitelistSubject subject, WhitelistReason reason,
                             WhitelistValidity validity, WhitelistStatus status, StaffAction proposed,
                             Optional<StaffAction> decided, Optional<StaffAction> revoked) {

    public WhitelistEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(validity, "validity");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(proposed, "proposed");
        Objects.requireNonNull(decided, "decided");
        Objects.requireNonNull(revoked, "revoked");
        if (decided.isPresent() == (status == WhitelistStatus.PROPOSED)
                || revoked.isPresent() != (status == WhitelistStatus.REVOKED)) {
            throw new IllegalArgumentException("A whitelist entry's actions must fit its status " + status);
        }
    }

    public static WhitelistEntry propose(WhitelistEntryId id, WhitelistSubject subject, WhitelistReason reason,
                                         WhitelistValidity validity, StaffAction proposed) {
        return new WhitelistEntry(id, subject, reason, validity, WhitelistStatus.PROPOSED, proposed,
                Optional.empty(), Optional.empty());
    }

    public WhitelistEntry approve(StaffAction approval) {
        requireDecidableBy(approval.by());
        return with(WhitelistStatus.APPROVED, Optional.of(approval), Optional.empty());
    }

    public WhitelistEntry reject(StaffAction rejection) {
        requireDecidableBy(rejection.by());
        return with(WhitelistStatus.REJECTED, Optional.of(rejection), Optional.empty());
    }

    public WhitelistEntry revoke(StaffAction revocation) {
        if (!isInForce(revocation.at())) {
            throw WhitelistConflictException.notInForce();
        }
        return with(WhitelistStatus.REVOKED, decided, Optional.of(revocation));
    }

    /** When it stops applying, or stopped being considered; none while it waits for a decision. */
    public Optional<Instant> endsAt() {
        return switch (status) {
            case PROPOSED -> Optional.empty();
            case REJECTED -> decided.map(StaffAction::at);
            case APPROVED -> decided.map(approval -> validity.endFrom(approval.at()));
            case REVOKED -> revoked.map(StaffAction::at);
        };
    }

    public boolean isInForce(Instant now) {
        return status == WhitelistStatus.APPROVED && endsAt().filter(now::isBefore).isPresent();
    }

    /** The latest thing that was done to it. */
    public StaffAction latestAction() {
        return revoked.or(() -> decided).orElse(proposed);
    }

    private void requireDecidableBy(StaffId supervisor) {
        if (status != WhitelistStatus.PROPOSED) {
            throw WhitelistConflictException.notProposed();
        }
        if (supervisor.equals(proposed.by())) {
            throw new WhitelistSelfDecisionException();
        }
    }

    private WhitelistEntry with(WhitelistStatus next, Optional<StaffAction> decision,
                                Optional<StaffAction> revocation) {
        return new WhitelistEntry(id, subject, reason, validity, next, proposed, decision, revocation);
    }
}
