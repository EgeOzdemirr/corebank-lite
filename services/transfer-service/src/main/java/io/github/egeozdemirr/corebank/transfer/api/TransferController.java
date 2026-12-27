package io.github.egeozdemirr.corebank.transfer.api;

import io.github.egeozdemirr.corebank.transfer.application.ApproveTransferService;
import io.github.egeozdemirr.corebank.transfer.application.CreateTransferService;
import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.application.PageQuery;
import io.github.egeozdemirr.corebank.transfer.application.RejectTransferService;
import io.github.egeozdemirr.corebank.transfer.application.Requester;
import io.github.egeozdemirr.corebank.transfer.application.TransferDecisionCommand;
import io.github.egeozdemirr.corebank.transfer.application.TransferQueryService;
import io.github.egeozdemirr.corebank.transfer.application.Viewer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.domain.viewing.ViewReason;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.net.URI;
import java.util.Optional;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP translation only: request to command, transfer to response and status code. The acting user is the
 * authenticated requester from the access token (ADR-0012); who may call which endpoint is decided before this
 * controller, which customer and transfer they may touch by the use cases.
 */
@RestController
@RequestMapping(TransferController.BASE_PATH)
@Tag(name = "Transfers")
@SecurityRequirement(name = TransferController.BEARER_TOKEN)
public class TransferController {

    public static final String BEARER_TOKEN = "bearerToken";
    static final String BASE_PATH = "/api/v1/transfers";
    static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    static final String FORBIDDEN = "403";
    static final String NOT_FOUND = "404";
    static final String CONFLICT = "409";
    static final String UNPROCESSABLE = "422";
    static final String DEFAULT_PAGE_SIZE = "20";
    static final int MAX_PAGE_SIZE = 100;
    static final String PAGE_DESCRIPTION = "Zero-based page number";
    static final String SIZE_DESCRIPTION = "Items per page, 1 to 100";

    /**
     * Shown on every write endpoint. Create reads the key itself (the database keeps it as a second guard); approval
     * and rejection only need it for the idempotency check that runs before them.
     */
    static final String IDEMPOTENCY_KEY_DESCRIPTION = "Required. A repeated request with the same key and "
            + "body within 24 hours gets the first response again (Idempotent-Replayed: true) instead of being "
            + "processed twice; a different body with the same key is refused (422). Use a new UUID per operation.";

    private final CreateTransferService createTransferService;
    private final ApproveTransferService approveTransferService;
    private final RejectTransferService rejectTransferService;
    private final TransferQueryService transferQueryService;

    public TransferController(CreateTransferService createTransferService,
                              ApproveTransferService approveTransferService,
                              RejectTransferService rejectTransferService,
                              TransferQueryService transferQueryService) {
        this.createTransferService = createTransferService;
        this.approveTransferService = approveTransferService;
        this.rejectTransferService = rejectTransferService;
        this.transferQueryService = transferQueryService;
    }

    @PostMapping
    @Operation(summary = "Request a transfer from one's own account (customer login with TRANSFER_CREATE); up to the "
            + "approval threshold it is approved and posted at once")
    @ApiResponse(responseCode = "201", description = "Recorded and finished. This does NOT mean success: status is "
            + "POSTED, or FAILED with a failureCode when account-service definitely rejected the posting.")
    @ApiResponse(responseCode = "202", description = "Recorded and not finished: PENDING_APPROVAL (waits for a "
            + "checker) or APPROVED (posting outcome unknown, completed later with the same posting id)")
    @ApiResponse(responseCode = "400", description = "Invalid request; nothing was recorded")
    @ApiResponse(responseCode = FORBIDDEN, description = "Not a customer login (CUSTOMER_IDENTITY_REQUIRED), or the "
            + "source account belongs to another customer (SOURCE_ACCOUNT_NOT_OWNED); nothing was recorded")
    @ApiResponse(responseCode = NOT_FOUND, description = "Unknown source or target account; nothing was recorded")
    @ApiResponse(responseCode = UNPROCESSABLE, description = "Limit exceeded or account closed; nothing was recorded")
    @ApiResponse(responseCode = "503", description = "account-service unreachable; nothing was recorded")
    @ApiResponse(responseCode = CONFLICT, description = "The Idempotency-Key is still in use by a running request, or "
            + "already created another transfer (Location points to it)")
    @ApiResponse(responseCode = UNPROCESSABLE, description = "The Idempotency-Key was used for a different request")
    public ResponseEntity<TransferResponse> createTransfer(
            @AuthenticationPrincipal Requester requester,
            @Parameter(description = IDEMPOTENCY_KEY_DESCRIPTION) @RequestHeader(IDEMPOTENCY_KEY_HEADER)
            String idempotencyKey,
            @Valid @RequestBody CreateTransferRequest request) {
        Transfer transfer = createTransferService.create(
                request.toCommand(requester, new IdempotencyKey(idempotencyKey)));
        return ResponseEntity.status(finished(transfer) ? HttpStatus.CREATED : HttpStatus.ACCEPTED)
                .location(URI.create(BASE_PATH + "/" + transfer.id()))
                .body(TransferResponse.from(transfer));
    }

    @PostMapping("/{transferId}/approval")
    @Operation(summary = "Approve a transfer as checker (TRANSFER_APPROVE, not its maker); it is posted right after")
    @ApiResponse(responseCode = "200", description = "Finished: POSTED, or FAILED with a failureCode")
    @ApiResponse(responseCode = "202", description = "APPROVED, posting outcome unknown; completed later")
    @ApiResponse(responseCode = CONFLICT, description = "Not waiting for approval, or the approval expired "
            + "(APPROVAL_EXPIRED; the transfer is now FAILED)")
    @ApiResponse(responseCode = UNPROCESSABLE, description = "The maker cannot approve their own transfer")
    @Parameter(name = IDEMPOTENCY_KEY_HEADER, in = ParameterIn.HEADER, required = true,
            description = IDEMPOTENCY_KEY_DESCRIPTION)
    public ResponseEntity<TransferResponse> approveTransfer(@AuthenticationPrincipal Requester requester,
                                                            @PathVariable UUID transferId) {
        Transfer transfer = approveTransferService.approve(decision(transferId, requester));
        return ResponseEntity.status(finished(transfer) ? HttpStatus.OK : HttpStatus.ACCEPTED)
                .body(TransferResponse.from(transfer));
    }

    @PostMapping("/{transferId}/rejection")
    @Operation(summary = "Reject a transfer as checker (TRANSFER_APPROVE, not its maker): FAILED with "
            + "REJECTED_BY_CHECKER")
    @ApiResponse(responseCode = "200", description = "FAILED with failureCode REJECTED_BY_CHECKER")
    @ApiResponse(responseCode = CONFLICT, description = "Not waiting for approval, or the approval expired")
    @ApiResponse(responseCode = UNPROCESSABLE, description = "The maker cannot reject their own transfer")
    @Parameter(name = IDEMPOTENCY_KEY_HEADER, in = ParameterIn.HEADER, required = true,
            description = IDEMPOTENCY_KEY_DESCRIPTION)
    public TransferResponse rejectTransfer(@AuthenticationPrincipal Requester requester,
                                           @PathVariable UUID transferId) {
        return TransferResponse.from(rejectTransferService.reject(decision(transferId, requester)));
    }

    @GetMapping
    @Operation(summary = "List transfers, newest first: every transfer for a reviewer (TRANSFER_APPROVE or "
            + "TRANSFER_REVERSE), only one's own for anyone else; status=PENDING_APPROVAL is the approval queue")
    @ApiResponse(responseCode = "400", description = "Unknown status, or page or size out of range")
    @Parameter(name = ViewerResolver.REASON, in = ParameterIn.QUERY, description = ViewerResolver.REASON_DESCRIPTION,
            schema = @Schema(implementation = ViewReason.class))
    public TransferPageResponse listTransfers(
            @Parameter(hidden = true) Viewer viewer,
            @Parameter(description = "Only transfers in this status") @RequestParam(required = false)
            TransferStatus status,
            @Parameter(description = PAGE_DESCRIPTION) @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @Parameter(description = SIZE_DESCRIPTION) @RequestParam(defaultValue = DEFAULT_PAGE_SIZE)
            @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        return TransferPageResponse.from(
                transferQueryService.listTransfers(Optional.ofNullable(status), new PageQuery(page, size), viewer));
    }

    @GetMapping("/{transferId}")
    @Operation(summary = "Get a transfer: its maker, or a reviewer (TRANSFER_APPROVE or TRANSFER_REVERSE)")
    @ApiResponse(responseCode = NOT_FOUND, description = "Unknown, or not visible to the requester")
    @Parameter(name = ViewerResolver.REASON, in = ParameterIn.QUERY, description = ViewerResolver.REASON_DESCRIPTION,
            schema = @Schema(implementation = ViewReason.class))
    public TransferResponse getTransfer(@Parameter(hidden = true) Viewer viewer, @PathVariable UUID transferId) {
        return TransferResponse.from(transferQueryService.getTransfer(new TransferId(transferId), viewer));
    }

    private static TransferDecisionCommand decision(UUID transferId, Requester requester) {
        return new TransferDecisionCommand(new TransferId(transferId), requester.user());
    }

    /** POSTED and FAILED will not change any more without a new action; the others still will. */
    private static boolean finished(Transfer transfer) {
        return transfer.status() == TransferStatus.POSTED || transfer.status() == TransferStatus.FAILED;
    }
}
