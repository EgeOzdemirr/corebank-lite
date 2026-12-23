package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.AccountHolder;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ScreeningBasis;
import java.time.Instant;
import java.util.List;

/** The account holders to screen again when a list changes, their names encrypted (ADR-0030, ADR-0031). */
public interface AccountHolders {

    /** @return whether the holder was added; false if the account's holder is stored already */
    boolean addIfAbsent(AccountHolder holder, Instant recordedAt);

    /** Holders recorded before the given time that were not screened with this basis yet, the oldest first. */
    List<AccountHolder> notScreenedWith(ScreeningBasis basis, Instant recordedBefore, int limit);

    void markScreened(List<AccountHolder> holders, ScreeningBasis basis, Instant screenedAt);
}
