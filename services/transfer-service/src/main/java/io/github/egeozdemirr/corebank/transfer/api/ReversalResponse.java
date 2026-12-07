package io.github.egeozdemirr.corebank.transfer.api;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalRejection;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalSnapshot;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalTimeline;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * A reversal as recorded, for staff only (ADR-0016): the reason code and the staff ids are never shown to the
 * customer. Accounts and IBANs are those of the transfer and are read there.
 */
@Schema(description = "A reversal as recorded. Always read status: an approved reversal can still be REJECTED by the "
        + "ledger, in which case rejectionCode says why.")
public record ReversalResponse(
        UUID reversalId,
        UUID transferId,
        @Schema(description = "PENDING_APPROVAL, APPROVED, POSTED or REJECTED. APPROVED after an approval means the "
                + "posting outcome is not known yet; the reversal will be completed later.")
        String status,
        String reasonCode,
        @Schema(description = "The full amount of the transfer; there are no partial reversals")
        MoneyResponse amount,
        String requesterUserId,
        @Schema(description = "User who approved or rejected the reversal; null while nobody decided")
        String checkerUserId,
        @Schema(description = "Stable reason when status is REJECTED: REJECTED_BY_CHECKER, or the ledger's refusal "
                + "such as INSUFFICIENT_FUNDS")
        String rejectionCode,
        Instant requestedAt,
        Instant approvedAt,
        Instant postedAt,
        Instant rejectedAt) {

    static ReversalResponse from(TransferReversal reversal) {
        ReversalSnapshot state = reversal.snapshot();
        ReversalTimeline timeline = state.timeline();
        return new ReversalResponse(state.id().value(), state.transferId().value(), state.status().name(),
                state.reason().name(), MoneyResponse.from(state.order().amount()), state.requester().value(),
                Optional.ofNullable(state.checker()).map(UserId::value).orElse(null),
                Optional.ofNullable(state.rejection()).map(ReversalRejection::code).orElse(null),
                timeline.requestedAt(), timeline.approved().orElse(null), timeline.posted().orElse(null),
                timeline.rejected().orElse(null));
    }
}
