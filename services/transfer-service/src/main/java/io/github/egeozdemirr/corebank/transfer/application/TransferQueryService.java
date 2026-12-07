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
 * holds only the transfers they may see.
 */
@Service
@Transactional(readOnly = true)
public class TransferQueryService {

    private final TransferReader transferReader;
    private final TransferListing transferListing;

    public TransferQueryService(TransferReader transferReader, TransferListing transferListing) {
        this.transferReader = transferReader;
        this.transferListing = transferListing;
    }

    public Transfer getTransfer(TransferId transferId, Requester requester) {
        return transferReader.findById(transferId)
                .filter(requester::maySee)
                .orElseThrow(() -> new TransferNotFoundException(transferId));
    }

    /** Every transfer for a reviewer, only the requester's own for anyone else, as {@link Requester#maySee} says. */
    public PageResult<Transfer> listTransfers(Optional<TransferStatus> status, PageQuery page, Requester requester) {
        TransferListFilter filter = new TransferListFilter(status.orElse(null),
                requester.reviewer() ? null : requester.user());
        return transferListing.list(filter, page);
    }
}
