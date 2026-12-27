package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.util.List;
import java.util.Objects;

/**
 * What somebody looked at (ADR-0037): identifiers only, nothing of what was shown.
 *
 * @param transfers the transfers, or those the reversals are of
 */
public record ViewedItems(Resource resource, List<TransferId> transfers, List<ReversalId> reversals) {

    public ViewedItems {
        Objects.requireNonNull(resource, "resource");
        transfers = List.copyOf(transfers);
        reversals = List.copyOf(reversals);
    }

    static ViewedItems of(Transfer transfer) {
        return new ViewedItems(Resource.TRANSFER, List.of(transfer.id()), List.of());
    }

    static ViewedItems of(TransferReversal reversal) {
        return new ViewedItems(Resource.REVERSAL, List.of(reversal.transferId()), List.of(reversal.id()));
    }

    static ViewedItems ofTransfers(List<Transfer> page) {
        return new ViewedItems(Resource.TRANSFER_LIST, page.stream().map(Transfer::id).toList(), List.of());
    }

    /** A transfer whose first reversal was rejected may have a second one on the page, and is named once. */
    static ViewedItems ofReversals(List<TransferReversal> page) {
        return new ViewedItems(Resource.REVERSAL_LIST,
                page.stream().map(TransferReversal::transferId).distinct().toList(),
                page.stream().map(TransferReversal::id).toList());
    }

    /** The names are part of the published event. */
    public enum Resource {
        TRANSFER_LIST, TRANSFER, REVERSAL_LIST, REVERSAL
    }
}
