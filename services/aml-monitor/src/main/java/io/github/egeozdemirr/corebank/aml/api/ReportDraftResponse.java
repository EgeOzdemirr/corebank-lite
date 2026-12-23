package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureProposal;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReportDraft;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The draft of a suspicious transaction report, parties masked (ADR-0032). It says itself that it is simulated: no
 * authority receives it.
 */
public record ReportDraftResponse(String notice, UUID caseId, int caseVersion, @Nullable UUID customerId,
                                  UUID accountId,
                                  Status status, ClosureReason reasonCode, Instant activityFrom, Instant activityUntil,
                                  String draftedBy, Instant draftedAt, @Nullable String approvedBy,
                                  @Nullable Instant approvedAt, List<AlertResponse> alerts) {

    static final String NOTICE = "SIMULATED DRAFT - sent to no authority";

    public ReportDraftResponse {
        alerts = List.copyOf(alerts);
    }

    static ReportDraftResponse from(ReportDraft draft) {
        AmlCase reported = draft.reported();
        ClosureProposal conclusion = draft.conclusion();
        return new ReportDraftResponse(NOTICE, reported.id().value(), reported.version(),
                reported.customer().map(CustomerId::value).orElse(null), reported.account().value(),
                reported.closed().isPresent() ? Status.APPROVED : Status.AWAITING_APPROVAL, conclusion.reason(),
                draft.activityFrom(), draft.activityUntil(), conclusion.proposed().by().value(),
                conclusion.proposed().at(), reported.closed().map(closed -> closed.by().value()).orElse(null),
                reported.closed().map(StaffAction::at).orElse(null), draft.alerts().stream()
                        .map(reportedAlert -> AlertResponse.from(reportedAlert.alert(), reportedAlert.parties()))
                        .toList());
    }

    /** Whether the second person has agreed. */
    public enum Status {
        AWAITING_APPROVAL,
        APPROVED
    }
}
