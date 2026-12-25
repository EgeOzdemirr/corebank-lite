package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.operations.ReconciliationRun;
import java.util.List;

/** Every comparison of balances and ledger on record. */
public interface ReconciliationRuns {

    List<ReconciliationRun> all();
}
