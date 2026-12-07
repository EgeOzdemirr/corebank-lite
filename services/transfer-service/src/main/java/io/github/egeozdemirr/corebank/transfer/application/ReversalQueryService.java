package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.ReversalReader;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads reversals for reviewers only. The reason code (FRAUD_SUSPECTED above all) and the staff ids must never reach
 * the customer, who would otherwise learn of a fraud suspicion (ADR-0016); the customer sees only that the transfer
 * became REVERSED. Anyone else gets the same answer as for an unknown reversal.
 */
@Service
@Transactional(readOnly = true)
public class ReversalQueryService {

    private final ReversalReader reversalReader;

    public ReversalQueryService(ReversalReader reversalReader) {
        this.reversalReader = reversalReader;
    }

    public TransferReversal getReversal(TransferId transferId, ReversalId reversalId, Requester requester) {
        if (!requester.reviewer()) {
            throw new ReversalNotFoundException(reversalId);
        }
        return reversalReader.findById(reversalId)
                .filter(reversal -> reversal.transferId().equals(transferId))
                .orElseThrow(() -> new ReversalNotFoundException(reversalId));
    }
}
