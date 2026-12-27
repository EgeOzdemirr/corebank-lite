package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.TransferListing;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferReader;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads transfers for a requester; one they may not see answers exactly like an unknown one (ADR-0012), and a list
 * holds only the transfers they may see. What reviewers look at is recorded in the same transaction, before the answer,
 * so a view that cannot be recorded is not shown; "not found" does not roll back, because a refusal is recorded too
 * (ADR-0037).
 */
@Service
@Transactional(noRollbackFor = TransferNotFoundException.class)
public class TransferQueryService {

    private final TransferReader transferReader;
    private final TransferListing transferListing;
    private final ViewRecorder viewRecorder;

    public TransferQueryService(TransferReader transferReader, TransferListing transferListing,
                                ViewRecorder viewRecorder) {
        this.transferReader = transferReader;
        this.transferListing = transferListing;
        this.viewRecorder = viewRecorder;
    }

    public Transfer getTransfer(TransferId transferId, Viewer viewer) {
        Transfer transfer = transferReader.findById(transferId)
                .orElseThrow(() -> new TransferNotFoundException(transferId));
        if (!viewer.requester().maySee(transfer)) {
            viewRecorder.refused(viewer, ViewedItems.of(transfer));
            throw new TransferNotFoundException(transferId);
        }
        viewRecorder.shown(viewer, ViewedItems.of(transfer));
        return transfer;
    }

    /** Every transfer for a reviewer, only the requester's own for anyone else, as {@link Requester#maySee} says. */
    public PageResult<Transfer> listTransfers(Optional<TransferStatus> status, PageQuery page, Viewer viewer) {
        Requester requester = viewer.requester();
        TransferListFilter filter = new TransferListFilter(status.orElse(null),
                requester.reviewer() ? null : requester.user());
        PageResult<Transfer> transfers = transferListing.list(filter, page);
        viewRecorder.shown(viewer, ViewedItems.ofTransfers(transfers.items()));
        return transfers;
    }
}
