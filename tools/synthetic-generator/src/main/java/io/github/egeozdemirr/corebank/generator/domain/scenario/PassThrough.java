package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Bank;
import io.github.egeozdemirr.corebank.generator.domain.Expectation;
import io.github.egeozdemirr.corebank.generator.domain.Randomness;
import io.github.egeozdemirr.corebank.generator.domain.SimulatedPeriod;
import io.github.egeozdemirr.corebank.generator.domain.SuspiciousPattern;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticAccount;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.TransferPosting;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** A large amount arrives and most of it leaves again within hours, to another account (R02). */
public final class PassThrough implements Scenario {

    private static final Duration SECOND = Duration.ofSeconds(1);

    private final PassThroughSettings settings;

    public PassThrough(PassThroughSettings settings) {
        this.settings = settings;
    }

    @Override
    public void play(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness) {
        for (int instance = 0; instance < settings.instances(); instance++) {
            passThrough(bank, period, activeAccounts, randomness, Expectation.SUSPICIOUS);
        }
        for (int nearMiss = 0; nearMiss < settings.nearMisses(); nearMiss++) {
            passThrough(bank, period, activeAccounts, randomness, Expectation.NEAR_MISS);
        }
    }

    private void passThrough(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts,
                             Randomness randomness, Expectation expectation) {
        SyntheticAccount subject = activeAccounts.takeSubject(randomness);
        Instant arrival = period.momentLeaving(settings.nearMissDelay(), randomness);
        BigDecimal incoming = randomness.amountBetween(settings.incomingFrom(), settings.incomingTo());
        TransferPosting in = bank.transfer(activeAccounts.counterpartOf(subject, randomness), subject, incoming,
                arrival);
        Duration delay = expectation == Expectation.SUSPICIOUS
                ? SECOND.plus(randomness.upTo(settings.maximumDelay().minus(SECOND)))
                : settings.nearMissDelay();
        TransferPosting out = bank.transfer(subject, activeAccounts.counterpartOf(subject, randomness),
                incoming.multiply(randomness.ratioBetween(settings.outgoingRatioFrom(), settings.outgoingRatioTo())),
                arrival.plus(delay));
        bank.label(SuspiciousPattern.PASS_THROUGH, expectation, subject, List.of(in, out));
    }
}
