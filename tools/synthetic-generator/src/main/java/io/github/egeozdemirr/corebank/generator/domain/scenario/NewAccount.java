package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Bank;
import io.github.egeozdemirr.corebank.generator.domain.Expectation;
import io.github.egeozdemirr.corebank.generator.domain.Randomness;
import io.github.egeozdemirr.corebank.generator.domain.SimulatedPeriod;
import io.github.egeozdemirr.corebank.generator.domain.SuspiciousPattern;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticAccount;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.TransferPosting;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** An account opened during the period that sends a large amount within days (R04). */
public final class NewAccount implements Scenario {

    private static final Duration SECOND = Duration.ofSeconds(1);

    private final NewAccountSettings settings;

    public NewAccount(NewAccountSettings settings) {
        this.settings = settings;
    }

    @Override
    public void play(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness) {
        for (int instance = 0; instance < settings.instances(); instance++) {
            open(bank, period, activeAccounts, randomness, Expectation.SUSPICIOUS);
        }
        for (int nearMiss = 0; nearMiss < settings.nearMisses(); nearMiss++) {
            open(bank, period, activeAccounts, randomness, Expectation.NEAR_MISS);
        }
    }

    private void open(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness,
                      Expectation expectation) {
        Instant openedAt = period.momentLeaving(settings.nearMissAfter(), randomness);
        SyntheticAccount subject = bank.openAccount(openedAt);
        Duration after = expectation == Expectation.SUSPICIOUS
                ? SECOND.plus(randomness.upTo(settings.within().minus(SECOND)))
                : settings.nearMissAfter();
        TransferPosting large = bank.transfer(subject, activeAccounts.counterpartOf(subject, randomness),
                randomness.amountBetween(settings.amountFrom(), settings.amountTo()), openedAt.plus(after));
        bank.label(SuspiciousPattern.NEW_ACCOUNT, expectation, subject, List.of(large));
    }
}
