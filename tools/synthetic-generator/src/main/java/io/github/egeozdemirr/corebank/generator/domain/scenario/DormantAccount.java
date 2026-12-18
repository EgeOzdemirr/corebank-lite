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
 * An account used a little long ago, then quiet, then suddenly sending a large amount (R03). Its near misses were quiet
 * for a few weeks only. Its blind spot receives the large amount instead, and keeps it. Its accounts take no part in
 * normal traffic, so nothing breaks the quiet.
 */
public final class DormantAccount implements Scenario {

    private static final Duration DAY = Duration.ofDays(1);
    private static final BigDecimal SMALLEST_AMOUNT = new BigDecimal("1.00");
    /**
     * Quiet periods vary by up to this fraction of their setting: a pattern's only grows longer and a near miss's only
     * shorter, so neither crosses the line between them.
     */
    private static final int QUIET_SPREAD = 4;

    private final DormantAccountSettings settings;

    public DormantAccount(DormantAccountSettings settings) {
        this.settings = settings;
    }

    @Override
    public void play(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness) {
        for (int instance = 0; instance < settings.instances(); instance++) {
            awaken(bank, period, activeAccounts, randomness, Expectation.SUSPICIOUS);
        }
        for (int nearMiss = 0; nearMiss < settings.nearMisses(); nearMiss++) {
            awaken(bank, period, activeAccounts, randomness, Expectation.NEAR_MISS);
        }
        for (int blindSpot = 0; blindSpot < settings.blindSpots(); blindSpot++) {
            awaken(bank, period, activeAccounts, randomness, Expectation.EXPECTED_MISS);
        }
    }

    private void awaken(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness,
                        Expectation expectation) {
        Instant awakening = period.momentLeaving(Duration.ZERO, randomness);
        Duration quiet = expectation == Expectation.NEAR_MISS
                ? settings.nearMissQuiet().minus(randomness.upTo(settings.nearMissQuiet().dividedBy(QUIET_SPREAD)))
                : settings.quiet().plus(randomness.upTo(settings.quiet().dividedBy(QUIET_SPREAD)));
        Instant lastActivity = awakening.minus(quiet);
        Instant openedAt = lastActivity.minus(DAY.multipliedBy(settings.earlierTransfers() + 1L));
        SyntheticAccount subject = bank.openAccount(openedAt);
        for (int earlier = settings.earlierTransfers(); earlier > 0; earlier--) {
            bank.transfer(subject, activeAccounts.counterpartOf(subject, randomness),
                    randomness.amountBetween(SMALLEST_AMOUNT, settings.earlierAmountTo()),
                    lastActivity.minus(DAY.multipliedBy(earlier - 1L)));
        }
        SyntheticAccount counterpart = activeAccounts.counterpartOf(subject, randomness);
        BigDecimal amount = randomness.amountBetween(settings.amountFrom(), settings.amountTo());
        if (expectation == Expectation.EXPECTED_MISS) {
            bank.label(SuspiciousPattern.LARGE_INTO_A_DORMANT_ACCOUNT, expectation, subject,
                    List.of(bank.transfer(counterpart, subject, amount, awakening)));
        } else {
            bank.label(SuspiciousPattern.DORMANT_ACCOUNT, expectation, subject,
                    List.of(bank.transfer(subject, counterpart, amount, awakening)));
        }
    }
}
