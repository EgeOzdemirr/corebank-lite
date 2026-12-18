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

/**
 * A large amount arrives and most of it leaves again within hours, to another account (R02). Its near misses pass on
 * only a small share, as soon. Its blind spot passes most of it on, but only days later.
 */
public final class PassThrough implements Scenario {

    private static final Duration SECOND = Duration.ofSeconds(1);

    private final PassThroughSettings settings;

    public PassThrough(PassThroughSettings settings) {
        this.settings = settings;
    }

    @Override
    public void play(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness) {
        Pass pass = new Pass(bank, period, activeAccounts, randomness);
        Duration soon = settings.maximumDelay().minus(SECOND);
        for (int instance = 0; instance < settings.instances(); instance++) {
            passThrough(pass, SuspiciousPattern.PASS_THROUGH,
                    Expectation.SUSPICIOUS, SECOND.plus(randomness.upTo(soon)),
                    randomness.ratioBetween(settings.outgoingRatioFrom(), settings.outgoingRatioTo()));
        }
        for (int nearMiss = 0; nearMiss < settings.nearMisses(); nearMiss++) {
            passThrough(pass, SuspiciousPattern.PASS_THROUGH,
                    Expectation.NEAR_MISS, SECOND.plus(randomness.upTo(soon)),
                    randomness.ratioBetween(settings.nearMissRatioFrom(), settings.nearMissRatioTo()));
        }
        Duration slowSpread = settings.slowDelayTo().minus(settings.slowDelayFrom());
        for (int blindSpot = 0; blindSpot < settings.blindSpots(); blindSpot++) {
            passThrough(pass, SuspiciousPattern.SLOW_PASS_THROUGH,
                    Expectation.EXPECTED_MISS, settings.slowDelayFrom().plus(randomness.upTo(slowSpread)),
                    randomness.ratioBetween(settings.outgoingRatioFrom(), settings.outgoingRatioTo()));
        }
    }

    private void passThrough(Pass pass, SuspiciousPattern pattern, Expectation expectation, Duration delay,
                             BigDecimal outgoingRatio) {
        SyntheticAccount subject = pass.activeAccounts().takeSubject(pass.randomness());
        Instant arrival = pass.period().momentLeaving(settings.slowDelayTo(), pass.randomness());
        BigDecimal incoming = pass.randomness().amountBetween(settings.incomingFrom(), settings.incomingTo());
        TransferPosting in = pass.bank().transfer(pass.activeAccounts().counterpartOf(subject, pass.randomness()),
                subject, incoming, arrival);
        TransferPosting out = pass.bank().transfer(subject,
                pass.activeAccounts().counterpartOf(subject, pass.randomness()), incoming.multiply(outgoingRatio),
                arrival.plus(delay));
        pass.bank().label(pattern, expectation, subject, List.of(in, out));
    }

    /** What every pass-through of a run acts on. */
    private record Pass(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness) {
    }
}
