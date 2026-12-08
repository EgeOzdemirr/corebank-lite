package io.github.egeozdemirr.corebank.account.domain.reconciliation;

import io.github.egeozdemirr.corebank.account.domain.account.AccountId;
import io.github.egeozdemirr.corebank.account.domain.ledger.PostingId;
import io.github.egeozdemirr.corebank.account.domain.money.Money;
import java.util.Objects;

/**
 * One difference a reconciliation run found (ADR-0023). {@code expected} is what double entry requires (the balance
 * derived from the ledger, or zero for a total), {@code recorded} what the books hold (the account's stored balance, or
 * the actual total). The subject is an identifier only, an account id, a currency code or a posting id: never an IBAN
 * or a name, so a finding can be logged, stored and shown without personal data.
 */
public record Imbalance(ImbalanceCheck check, String subject, Money expected, Money recorded) {

    public Imbalance {
        Objects.requireNonNull(check, "check");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(recorded, "recorded");
        if (recorded.minus(expected).isZero()) {
            throw new IllegalArgumentException("An imbalance needs a difference: " + check + " " + subject);
        }
    }

    /** A customer account whose stored balance is not the signed sum of its ledger lines. */
    public static Imbalance ofAccount(AccountId account, Money ledgerBalance, Money storedBalance) {
        return new Imbalance(ImbalanceCheck.ACCOUNT_BALANCE, account.toString(), ledgerBalance, storedBalance);
    }

    /** The whole ledger's lines in one currency, which must add up to zero. */
    public static Imbalance ofCurrency(Money ledgerTotal) {
        return new Imbalance(ImbalanceCheck.CURRENCY_TOTAL, ledgerTotal.currency().getCurrencyCode(),
                Money.zero(ledgerTotal.currency()), ledgerTotal);
    }

    /** The lines of one posting in one currency, which must add up to zero. */
    public static Imbalance ofPosting(PostingId posting, Money postingTotal) {
        return new Imbalance(ImbalanceCheck.POSTING_TOTAL, posting.toString(), Money.zero(postingTotal.currency()),
                postingTotal);
    }

    /** Recorded minus expected: positive when the books hold more than double entry allows. */
    public Money difference() {
        return recorded.minus(expected);
    }
}
