package io.github.egeozdemirr.corebank.transfer.domain.policy;

import io.github.egeozdemirr.corebank.transfer.domain.exception.DailyLimitExceededException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.SingleTransactionLimitExceededException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.UnsupportedCurrencyException;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import java.util.Collection;
import java.util.Currency;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Approval threshold and limits per currency, under a version that transfer events name. A currency without a policy
 * cannot be transferred.
 */
public final class TransferPolicy {

    private final int version;
    private final Map<Currency, CurrencyPolicy> policies;

    public TransferPolicy(int version, Collection<CurrencyPolicy> currencyPolicies) {
        if (version <= 0) {
            throw new IllegalArgumentException("Transfer policy version must be positive but was " + version);
        }
        this.version = version;
        this.policies = currencyPolicies.stream().collect(Collectors.toUnmodifiableMap(
                CurrencyPolicy::currency, Function.identity()));
    }

    /** "Above the threshold" is strict: an amount equal to the threshold is approved automatically. */
    public ApprovalDecision decideApproval(Money amount) {
        return new ApprovalDecision(amount.isGreaterThan(policyFor(amount.currency()).approvalThreshold()),
                Optional.of(version));
    }

    public int version() {
        return version;
    }

    /** Every value of this version, in a fixed order: two policies with the same text decide the same. */
    public String canonicalText() {
        return policies.values().stream()
                .map(policy -> "%s approval>%s single<=%s daily<=%s".formatted(policy.currency().getCurrencyCode(),
                        plain(policy.approvalThreshold()), plain(policy.singleTransactionLimit()),
                        plain(policy.dailyLimit())))
                .sorted().collect(Collectors.joining("\n"));
    }

    private static String plain(Money money) {
        return money.amount().toPlainString();
    }

    public void requireWithinSingleTransactionLimit(Money amount) {
        Money limit = policyFor(amount.currency()).singleTransactionLimit();
        if (amount.isGreaterThan(limit)) {
            throw new SingleTransactionLimitExceededException(amount, limit);
        }
    }

    /** The limit itself, for stores that check and reserve the daily total in one atomic step. */
    public Money dailyLimit(Currency currency) {
        return policyFor(currency).dailyLimit();
    }

    /** {@code usedToday}: what the source account already transferred on the business day, in the same currency. */
    public void requireWithinDailyLimit(Money usedToday, Money amount) {
        Money limit = dailyLimit(amount.currency());
        if (usedToday.plus(amount).isGreaterThan(limit)) {
            throw new DailyLimitExceededException(amount, limit);
        }
    }

    private CurrencyPolicy policyFor(Currency currency) {
        CurrencyPolicy policy = policies.get(currency);
        if (policy == null) {
            throw new UnsupportedCurrencyException(currency.getCurrencyCode());
        }
        return policy;
    }
}
