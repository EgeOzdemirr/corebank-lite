package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.ReversalListing;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalReader;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads reversals for reviewers only. The reason code (FRAUD_SUSPECTED above all) and the staff ids must never reach
 * the customer, who would otherwise learn of a fraud suspicion (ADR-0016); the customer sees only that the transfer
 * became REVERSED. Anyone else gets the same answer as for an unknown reversal. Views and refusals are recorded as in
 * {@link TransferQueryService} (ADR-0037).
 */
@Service
@Transactional(noRollbackFor = ReversalNotFoundException.class)
public class ReversalQueryService {

    private final ReversalReader reversalReader;
    private final ReversalListing reversalListing;
    private final ViewRecorder viewRecorder;

    public ReversalQueryService(ReversalReader reversalReader, ReversalListing reversalListing,
                                ViewRecorder viewRecorder) {
        this.reversalReader = reversalReader;
        this.reversalListing = reversalListing;
        this.viewRecorder = viewRecorder;
    }

    public TransferReversal getReversal(TransferId transferId, ReversalId reversalId, Viewer viewer) {
        TransferReversal reversal = reversalReader.findById(reversalId)
                .filter(found -> found.transferId().equals(transferId))
                .orElseThrow(() -> new ReversalNotFoundException(reversalId));
        if (!viewer.requester().reviewer()) {
            viewRecorder.refused(viewer, ViewedItems.of(reversal));
            throw new ReversalNotFoundException(reversalId);
        }
        viewRecorder.shown(viewer, ViewedItems.of(reversal));
        return reversal;
    }

    /** The reviewers' queue; anyone else sees an empty list, as they see no single reversal. */
    public PageResult<TransferReversal> listReversals(Optional<ReversalStatus> status, PageQuery page,
                                                      Viewer viewer) {
        if (!viewer.requester().reviewer()) {
            return PageResult.empty(page);
        }
        PageResult<TransferReversal> reversals = reversalListing.list(status, page);
        viewRecorder.shown(viewer, ViewedItems.ofReversals(reversals.items()));
        return reversals;
    }
}
