package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.TransferReader;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads transfers for a requester; one they may not see answers exactly like an unknown one (ADR-0012). */
@Service
@Transactional(readOnly = true)
public class TransferQueryService {

    private final TransferReader transferReader;

    public TransferQueryService(TransferReader transferReader) {
        this.transferReader = transferReader;
    }

    public Transfer getTransfer(TransferId transferId, Requester requester) {
        return transferReader.findById(transferId)
                .filter(requester::maySee)
                .orElseThrow(() -> new TransferNotFoundException(transferId));
    }
}
