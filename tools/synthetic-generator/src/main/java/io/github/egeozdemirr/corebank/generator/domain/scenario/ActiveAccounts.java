package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Randomness;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticAccount;
import java.util.ArrayList;
import java.util.List;

/**
 * The accounts of normal traffic that were open before the period and are used throughout it. A pattern built on one
 * of them takes it as its subject, so that no account carries two patterns; any of them can be a counterpart.
 */
public final class ActiveAccounts {

    /** A transfer needs a counterpart other than its subject. */
    private static final int FEWEST_ACCOUNTS = 2;

    private final List<SyntheticAccount> counterparts;
    private final List<SyntheticAccount> unusedSubjects;

    public ActiveAccounts(List<SyntheticAccount> accounts) {
        if (accounts.size() < FEWEST_ACCOUNTS) {
            throw new IllegalArgumentException("Patterns need at least two active accounts");
        }
        this.counterparts = List.copyOf(accounts);
        this.unusedSubjects = new ArrayList<>(accounts);
    }

    /** An account that no other pattern uses as its subject. */
    public SyntheticAccount takeSubject(Randomness randomness) {
        if (unusedSubjects.isEmpty()) {
            throw new IllegalStateException("More patterns than active accounts: raise the number of customers");
        }
        return unusedSubjects.remove(randomness.between(0, unusedSubjects.size() - 1));
    }

    /** Any active account other than the given one. */
    public SyntheticAccount counterpartOf(SyntheticAccount account, Randomness randomness) {
        SyntheticAccount counterpart = randomness.pick(counterparts);
        while (counterpart.accountId().equals(account.accountId())) {
            counterpart = randomness.pick(counterparts);
        }
        return counterpart;
    }
}
