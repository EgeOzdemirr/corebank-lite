package io.github.egeozdemirr.corebank.account.application;

import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerOwner;
import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

/**
 * Who asks, as the validated access token says (ADR-0012): the acting user, the customer the login belongs to (none
 * for staff) and whether the user administers accounts.
 *
 * @param actorUserId          the token's subject; written to the events this request causes
 * @param customerId           the customer of a customer login, or null for staff
 * @param accountAdministrator holds {@code ACCOUNT_ADMIN}
 */
public record Requester(String actorUserId, CustomerId customerId, boolean accountAdministrator)
        implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public Requester {
        Objects.requireNonNull(actorUserId, "actorUserId");
    }

    /**
     * Account administrators see every account, a customer only their own; nobody else sees any. The bank's funding
     * accounts belong to no customer, so only administrators see them.
     */
    public boolean maySee(Account account) {
        return accountAdministrator
                || account.owner() instanceof CustomerOwner owner && owner.customerId().equals(customerId);
    }
}
