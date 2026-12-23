package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureProposal;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A case as it stands. A decision on its closure names this version. */
public record CaseResponse(UUID caseId, UUID accountId, @Nullable UUID customerId, CaseStatus status, int version,
                           String openedBy, Instant openedAt, @Nullable String assignedTo,
                                   @Nullable ClosureResponse closure) {

    static CaseResponse from(AmlCase found) {
        return new CaseResponse(found.id().value(), found.account().value(),
                found.customer().map(CustomerId::value).orElse(null), found.status(), found.version(),
                found.opened().by().value(), found.opened().at(),
                found.assignee().map(StaffId::value).orElse(null),
                found.proposal().map(proposal -> ClosureResponse.from(proposal, found.closed())).orElse(null));
    }

    /** The proposed outcome, and who approved it once the case is closed. */
    public record ClosureResponse(ClosureOutcome outcome, ClosureReason reasonCode, String proposedBy,
                                  Instant proposedAt, @Nullable String closedBy, @Nullable Instant closedAt) {

        static ClosureResponse from(ClosureProposal proposal, Optional<StaffAction> closed) {
            return new ClosureResponse(proposal.outcome(), proposal.reason(), proposal.proposed().by().value(),
                    proposal.proposed().at(), closed.map(action -> action.by().value()).orElse(null),
                    closed.map(StaffAction::at).orElse(null));
        }
    }
}
