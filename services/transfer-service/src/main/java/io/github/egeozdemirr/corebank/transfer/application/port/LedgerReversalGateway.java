package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.application.ReversalPostingOutcome;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;

/**
 * Moves a posted transfer's money back in account-service with a compensating posting whose id is the reversal id,
 * which makes a repeated call safe (ADR-0009). The original posting's id is the transfer id (ADR-0004). Never throws
 * for remote failures: every result, including "unknown", is a {@link ReversalPostingOutcome}.
 */
public interface LedgerReversalGateway {

    ReversalPostingOutcome reverse(ReversalId reversalId, TransferId transferId);
}
