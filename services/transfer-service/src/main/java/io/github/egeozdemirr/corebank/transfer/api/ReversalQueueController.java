package io.github.egeozdemirr.corebank.transfer.api;

import io.github.egeozdemirr.corebank.transfer.application.PageQuery;
import io.github.egeozdemirr.corebank.transfer.application.ReversalQueryService;
import io.github.egeozdemirr.corebank.transfer.application.Viewer;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.viewing.ViewReason;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.Optional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP translation only for the reviewers' list of reversals across all transfers (ADR-0016): the panel's queue of
 * reversals waiting for a checker. A single reversal stays under its transfer ({@link ReversalController}).
 */
@RestController
@RequestMapping(ReversalQueueController.BASE_PATH)
@Tag(name = "Reversals")
@SecurityRequirement(name = TransferController.BEARER_TOKEN)
public class ReversalQueueController {

    static final String BASE_PATH = "/api/v1/reversals";

    private final ReversalQueryService reversalQueryService;

    public ReversalQueueController(ReversalQueryService reversalQueryService) {
        this.reversalQueryService = reversalQueryService;
    }

    @GetMapping
    @Operation(summary = "List reversals of all transfers, newest first: reviewers only (TRANSFER_APPROVE or "
            + "TRANSFER_REVERSE); status=PENDING_APPROVAL is the checkers' queue")
    @ApiResponse(responseCode = "400", description = "Unknown status, or page or size out of range")
    @ApiResponse(responseCode = TransferController.FORBIDDEN, description = "Not a reviewer")
    @Parameter(name = ViewerResolver.REASON, in = ParameterIn.QUERY, description = ViewerResolver.REASON_DESCRIPTION,
            schema = @Schema(implementation = ViewReason.class))
    public ReversalPageResponse listReversals(
            @Parameter(hidden = true) Viewer viewer,
            @Parameter(description = "Only reversals in this status") @RequestParam(required = false)
            ReversalStatus status,
            @Parameter(description = TransferController.PAGE_DESCRIPTION) @RequestParam(defaultValue = "0")
            @PositiveOrZero int page,
            @Parameter(description = TransferController.SIZE_DESCRIPTION)
            @RequestParam(defaultValue = TransferController.DEFAULT_PAGE_SIZE)
            @Min(1) @Max(TransferController.MAX_PAGE_SIZE) int size) {
        return ReversalPageResponse.from(
                reversalQueryService.listReversals(Optional.ofNullable(status), new PageQuery(page, size), viewer));
    }
}
