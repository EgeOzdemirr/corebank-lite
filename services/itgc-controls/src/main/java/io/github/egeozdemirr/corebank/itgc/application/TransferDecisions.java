package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision;
import java.util.List;

/** This service's record of who asked for and who checked every transfer and reversal, append-only. */
public interface TransferDecisions {

    /** Adds it, unless the same event is on record. */
    void add(TransferDecision decision);

    List<TransferDecision> all();
}
