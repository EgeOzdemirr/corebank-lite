package io.github.egeozdemirr.corebank.transfer.api;

import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.application.RequestReversalCommand;
import io.github.egeozdemirr.corebank.transfer.application.Requester;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalReason;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** A fixed reason code, never free text, so no personal data travels with a reversal (ADR-0016). */
public record RequestReversalRequest(
        @NotNull
        @Schema(description = "DUPLICATE_TRANSFER, WRONG_AMOUNT, WRONG_BENEFICIARY, FRAUD_SUSPECTED or "
                + "CUSTOMER_REQUEST", example = "DUPLICATE_TRANSFER")
        ReversalReason reasonCode) {

    RequestReversalCommand toCommand(TransferId transferId, Requester requester, IdempotencyKey idempotencyKey) {
        return new RequestReversalCommand(transferId, reasonCode, requester.user(), idempotencyKey);
    }
}
