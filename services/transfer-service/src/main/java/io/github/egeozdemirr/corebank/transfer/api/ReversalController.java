package io.github.egeozdemirr.corebank.transfer.api;

import io.github.egeozdemirr.corebank.transfer.application.ApproveReversalService;
import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.application.RejectReversalService;
import io.github.egeozdemirr.corebank.transfer.application.RequestReversalService;
import io.github.egeozdemirr.corebank.transfer.application.Requester;
import io.github.egeozdemirr.corebank.transfer.application.ReversalDecisionCommand;
import io.github.egeozdemirr.corebank.transfer.application.ReversalQueryService;
import io.github.egeozdemirr.corebank.transfer.application.Viewer;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.viewing.ViewReason;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP translation only for reversals of a transfer (ADR-0016). Who may call which endpoint is decided before this
 * controller; the use cases check the rest (maker-checker, the transfer in the path, reviewers-only reads).
 */
@RestController
@RequestMapping(ReversalController.BASE_PATH)
@Tag(name = "Reversals")
@SecurityRequirement(name = TransferController.BEARER_TOKEN)
public class ReversalController {

    static final String BASE_PATH = TransferController.BASE_PATH + "/{transferId}/reversals";

    private final RequestReversalService requestReversalService;
    private final ApproveReversalService approveReversalService;
    private final RejectReversalService rejectReversalService;
    private final ReversalQueryService reversalQueryService;

    public ReversalController(RequestReversalService requestReversalService,
                              ApproveReversalService approveReversalService,
                              RejectReversalService rejectReversalService,
                              ReversalQueryService reversalQueryService) {
        this.requestReversalService = requestReversalService;
        this.approveReversalService = approveReversalService;
        this.rejectReversalService = rejectReversalService;
        this.reversalQueryService = reversalQueryService;
    }

    @PostMapping
    @Operation(summary = "Ask to reverse a POSTED transfer (staff with TRANSFER_REVERSE); always waits for a checker")
    @ApiResponse(responseCode = "201", description = "Recorded as PENDING_APPROVAL; nothing moved yet")
    @ApiResponse(responseCode = "400", description = "Missing or unknown reason code; nothing was recorded")
    @ApiResponse(responseCode = TransferController.NOT_FOUND, description = "Unknown transfer; nothing was recorded")
    @ApiResponse(responseCode = TransferController.CONFLICT, description = "The transfer is not POSTED "
            + "(TRANSFER_NOT_REVERSIBLE), already has a pending or approved reversal (REVERSAL_ALREADY_ACTIVE), the "
            + "Idempotency-Key is in use by a running request, or already created another reversal (Location)")
    @ApiResponse(responseCode = TransferController.UNPROCESSABLE, description = "Posted more than the reversal "
            + "window ago (REVERSAL_WINDOW_CLOSED), or the Idempotency-Key was used for a different request")
    public ResponseEntity<ReversalResponse> requestReversal(
            @AuthenticationPrincipal Requester requester,
            @PathVariable UUID transferId,
            @Parameter(description = TransferController.IDEMPOTENCY_KEY_DESCRIPTION)
            @RequestHeader(TransferController.IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
            @Valid @RequestBody RequestReversalRequest request) {
        TransferReversal reversal = requestReversalService.request(
                request.toCommand(new TransferId(transferId), requester, new IdempotencyKey(idempotencyKey)));
        return ResponseEntity.created(location(reversal)).body(ReversalResponse.from(reversal));
    }

    @PostMapping("/{reversalId}/approval")
    @Operation(summary = "Approve a reversal as checker (TRANSFER_APPROVE; neither its requester nor the transfer's "
            + "checker); the money is moved back right after")
    @ApiResponse(responseCode = "200", description = "Finished: POSTED (the transfer is now REVERSED), or REJECTED "
            + "with the ledger's rejectionCode, for example INSUFFICIENT_FUNDS")
    @ApiResponse(responseCode = "202", description = "APPROVED, posting outcome unknown; completed later with the "
            + "same reversal id")
    @ApiResponse(responseCode = TransferController.NOT_FOUND,
            description = "Unknown reversal, or one of another transfer")
    @ApiResponse(responseCode = TransferController.CONFLICT, description = "Not waiting for approval "
            + "(INVALID_REVERSAL_TRANSITION)")
    @ApiResponse(responseCode = TransferController.UNPROCESSABLE, description = "The requester or the transfer's "
            + "checker cannot decide the reversal")
    @Parameter(name = TransferController.IDEMPOTENCY_KEY_HEADER, in = ParameterIn.HEADER, required = true,
            description = TransferController.IDEMPOTENCY_KEY_DESCRIPTION)
    public ResponseEntity<ReversalResponse> approveReversal(@AuthenticationPrincipal Requester requester,
                                                            @PathVariable UUID transferId,
                                                            @PathVariable UUID reversalId) {
        TransferReversal reversal = approveReversalService.approve(decision(transferId, reversalId, requester));
        return ResponseEntity.status(finished(reversal) ? HttpStatus.OK : HttpStatus.ACCEPTED)
                .body(ReversalResponse.from(reversal));
    }

    @PostMapping("/{reversalId}/rejection")
    @Operation(summary = "Reject a reversal as checker (TRANSFER_APPROVE; neither its requester nor the transfer's "
            + "checker): REJECTED with REJECTED_BY_CHECKER, the transfer stays POSTED")
    @ApiResponse(responseCode = "200", description = "REJECTED with rejectionCode REJECTED_BY_CHECKER")
    @ApiResponse(responseCode = TransferController.NOT_FOUND,
            description = "Unknown reversal, or one of another transfer")
    @ApiResponse(responseCode = TransferController.CONFLICT, description = "Not waiting for approval")
    @ApiResponse(responseCode = TransferController.UNPROCESSABLE, description = "The requester or the transfer's "
            + "checker cannot decide the reversal")
    @Parameter(name = TransferController.IDEMPOTENCY_KEY_HEADER, in = ParameterIn.HEADER, required = true,
            description = TransferController.IDEMPOTENCY_KEY_DESCRIPTION)
    public ReversalResponse rejectReversal(@AuthenticationPrincipal Requester requester,
                                           @PathVariable UUID transferId, @PathVariable UUID reversalId) {
        return ReversalResponse.from(rejectReversalService.reject(decision(transferId, reversalId, requester)));
    }

    @GetMapping("/{reversalId}")
    @Operation(summary = "Get a reversal: reviewers only (TRANSFER_APPROVE or TRANSFER_REVERSE). The reason code and "
            + "staff ids are never shown to the customer, who sees only the transfer's REVERSED status")
    @ApiResponse(responseCode = TransferController.NOT_FOUND,
            description = "Unknown, of another transfer, or not visible to the requester")
    @Parameter(name = ViewerResolver.REASON, in = ParameterIn.QUERY, description = ViewerResolver.REASON_DESCRIPTION,
            schema = @Schema(implementation = ViewReason.class))
    public ReversalResponse getReversal(@Parameter(hidden = true) Viewer viewer, @PathVariable UUID transferId,
                                        @PathVariable UUID reversalId) {
        return ReversalResponse.from(reversalQueryService.getReversal(new TransferId(transferId),
                new ReversalId(reversalId), viewer));
    }

    static URI location(TransferId transferId, ReversalId reversalId) {
        return URI.create(TransferController.BASE_PATH + "/" + transferId + "/reversals/" + reversalId);
    }

    private static URI location(TransferReversal reversal) {
        return location(reversal.transferId(), reversal.id());
    }

    /** After an approval only APPROVED is unfinished: the posting outcome is not known yet. */
    private static boolean finished(TransferReversal reversal) {
        return reversal.status() != ReversalStatus.APPROVED;
    }

    private static ReversalDecisionCommand decision(UUID transferId, UUID reversalId, Requester requester) {
        return new ReversalDecisionCommand(new TransferId(transferId), new ReversalId(reversalId), requester.user());
    }
}
