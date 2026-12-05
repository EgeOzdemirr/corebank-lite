package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

/**
 * Who is asking, taken from the validated access token (ADR-0012).
 *
 * @param user       the token's subject, recorded as maker or checker
 * @param customerId the customer this login acts for; {@code null} for staff logins
 * @param reviewer   holds a role that reviews other people's transfers ({@code TRANSFER_APPROVE} or
 *                   {@code TRANSFER_REVERSE}) and may therefore read any transfer
 */
public record Requester(UserId user, CustomerId customerId, boolean reviewer) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public Requester {
        Objects.requireNonNull(user, "user");
    }

    /** Reviewers see every transfer, anyone else only the ones they made; the rest looks unknown (404). */
    public boolean maySee(Transfer transfer) {
        return reviewer || transfer.order().maker().equals(user);
    }
}
