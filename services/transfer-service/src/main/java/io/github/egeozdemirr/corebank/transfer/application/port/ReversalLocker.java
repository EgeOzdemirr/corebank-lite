package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import java.util.Optional;

/**
 * Loads a reversal that the caller's transaction is about to change and locks it until commit, so two decisions on
 * one reversal run one after the other and the second fails the state machine instead of overwriting the first.
 */
public interface ReversalLocker {

    Optional<TransferReversal> lockById(ReversalId reversalId);
}
