package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.application.AccountHolders;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.AccountHolder;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ScreeningBasis;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The account holders in memory, with what each was screened with last. */
public final class InMemoryAccountHolders implements AccountHolders {

    private final Map<AccountId, Stored> stored = new LinkedHashMap<>();

    @Override
    public boolean addIfAbsent(AccountHolder holder, Instant recordedAt) {
        return stored.putIfAbsent(holder.account(), new Stored(holder, recordedAt, null)) == null;
    }

    @Override
    public List<AccountHolder> notScreenedWith(ScreeningBasis basis, Instant recordedBefore, int limit) {
        return stored.values().stream()
                .filter(row -> row.recordedAt().isBefore(recordedBefore) && !basis.equals(row.screenedWith()))
                .limit(limit).map(Stored::holder).toList();
    }

    @Override
    public void markScreened(List<AccountHolder> holders, ScreeningBasis basis, Instant screenedAt) {
        holders.forEach(holder -> stored.computeIfPresent(holder.account(),
                (account, row) -> new Stored(row.holder(), row.recordedAt(), basis)));
    }

    public int count() {
        return stored.size();
    }

    private record Stored(AccountHolder holder, Instant recordedAt, ScreeningBasis screenedWith) {
    }
}
