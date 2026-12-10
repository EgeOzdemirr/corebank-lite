package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.OwnedAccount;
import java.util.List;
import java.util.UUID;

/**
 * The consent's accounts that are still the customer's and open: id, IBAN and currency only. No holder name and no
 * TCKN: the third party knows its customer (ADR-0026). The IBAN is in this answer and nowhere else.
 */
public record ConsentedAccountsResponse(List<Account> accounts) {

    public ConsentedAccountsResponse {
        accounts = accounts == null ? List.of() : List.copyOf(accounts);
    }

    static ConsentedAccountsResponse from(List<OwnedAccount> accounts) {
        return new ConsentedAccountsResponse(accounts.stream()
                .map(account -> new Account(account.id().value(), account.iban().value(),
                        account.currency().getCurrencyCode()))
                .toList());
    }

    public record Account(UUID accountId, String iban, String currency) {
    }
}
