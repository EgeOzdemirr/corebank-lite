package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Bank;
import io.github.egeozdemirr.corebank.generator.domain.Expectation;
import io.github.egeozdemirr.corebank.generator.domain.Randomness;
import io.github.egeozdemirr.corebank.generator.domain.SimulatedPeriod;
import io.github.egeozdemirr.corebank.generator.domain.SuspiciousPattern;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticAccount;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * An account opened during the period that sends a large amount within days (R04). Its near misses send it weeks
 * later. Its blind spot receives the large amount within days instead, and keeps it.
 */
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
        for (int blindSpot = 0; blindSpot < settings.blindSpots(); blindSpot++) {
            open(bank, period, activeAccounts, randomness, Expectation.EXPECTED_MISS);
        }
    }

    private void open(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness,
                      Expectation expectation) {
        Instant openedAt = period.momentLeaving(settings.nearMissAfter(), randomness);
        SyntheticAccount subject = bank.openAccount(openedAt);
        Duration after = expectation == Expectation.NEAR_MISS
                ? settings.nearMissAfter()
                : SECOND.plus(randomness.upTo(settings.within().minus(SECOND)));
        SyntheticAccount counterpart = activeAccounts.counterpartOf(subject, randomness);
        BigDecimal amount = randomness.amountBetween(settings.amountFrom(), settings.amountTo());
        if (expectation == Expectation.EXPECTED_MISS) {
            bank.label(SuspiciousPattern.LARGE_INTO_A_NEW_ACCOUNT, expectation, subject,
                    List.of(bank.transfer(counterpart, subject, amount, openedAt.plus(after))));
        } else {
            bank.label(SuspiciousPattern.NEW_ACCOUNT, expectation, subject,
                    List.of(bank.transfer(subject, counterpart, amount, openedAt.plus(after))));
        }
    }
}
