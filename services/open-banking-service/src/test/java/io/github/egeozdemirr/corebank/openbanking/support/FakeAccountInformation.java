package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.AccountBalance;
import io.github.egeozdemirr.corebank.openbanking.application.AccountDirectoryUnavailableException;
import io.github.egeozdemirr.corebank.openbanking.application.AccountEntry;
import io.github.egeozdemirr.corebank.openbanking.application.Amount;
import io.github.egeozdemirr.corebank.openbanking.application.EntryDirection;
import io.github.egeozdemirr.corebank.openbanking.application.EntryPage;
import io.github.egeozdemirr.corebank.openbanking.application.PageRequest;
import io.github.egeozdemirr.corebank.openbanking.application.port.AccountInformation;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** account-service's balances and ledger lines as the test sets them up; the pages asked for are kept. */
public final class FakeAccountInformation implements AccountInformation {

    private static final Currency TRY = Currency.getInstance("TRY");

    private final Map<AccountId, BigDecimal> balances = new HashMap<>();
    private final Map<AccountId, List<AccountEntry>> entries = new HashMap<>();
    private final List<PageRequest> pagesAsked = new ArrayList<>();
    private boolean unavailable;

    /** The account with this balance and one credit of the same amount, posted at {@code postedAt}. */
    public void holds(AccountId account, String balance, Instant postedAt) {
        balances.put(account, new BigDecimal(balance));
        entries.put(account, List.of(new AccountEntry(UUID.randomUUID(), UUID.randomUUID(), "OPENING_DEPOSIT",
                EntryDirection.CREDIT, amount(balance), postedAt)));
    }

    public List<PageRequest> pagesAsked() {
        return List.copyOf(pagesAsked);
    }

    /** No accounts, nothing asked, and up; the Spring test context keeps this fake between tests. */
    public void reset() {
        balances.clear();
        entries.clear();
        pagesAsked.clear();
        unavailable = false;
    }

    public void goDown() {
        unavailable = true;
    }

    @Override
    public Optional<AccountBalance> balanceOf(AccountId account) {
        requireUp();
        return Optional.ofNullable(balances.get(account))
                .map(balance -> new AccountBalance(account, new Amount(balance, TRY)));
    }

    @Override
    public Optional<EntryPage> entriesOf(AccountId account, PageRequest page) {
        requireUp();
        pagesAsked.add(page);
        return Optional.ofNullable(entries.get(account))
                .map(lines -> new EntryPage(lines, page.page(), page.size(), lines.size()));
    }

    private void requireUp() {
        if (unavailable) {
            throw new AccountDirectoryUnavailableException(new IllegalStateException("account-service is down"));
        }
    }

    private static Amount amount(String value) {
        return new Amount(new BigDecimal(value), TRY);
    }
}
