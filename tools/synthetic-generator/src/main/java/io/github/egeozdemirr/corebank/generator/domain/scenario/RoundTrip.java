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
 * A large amount goes to another account and most of it comes back from that account one to three days later (R06).
 * The money stays with the other account for a day at least, so that it is a round trip and not also a pass-through of
 * the other account, which is any counterpart, as in real traffic, where an account may serve more than one scheme.
 * Its near misses get only a small share back, as soon. Its blind spots get the money back through a third account
 * (A to B, B to C, C to A), or later than the rule's window.
 */
public final class RoundTrip implements Scenario {

    private static final int HOPS_OF_A_CYCLE = 3;

    private final RoundTripSettings settings;

    public RoundTrip(RoundTripSettings settings) {
        this.settings = settings;
    }

    @Override
    public void play(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness) {
        Trip trip = new Trip(bank, period, activeAccounts, randomness);
        for (int instance = 0; instance < settings.instances(); instance++) {
            roundTrip(trip, Expectation.SUSPICIOUS,
                    randomness.ratioBetween(settings.returnedRatioFrom(), settings.returnedRatioTo()));
        }
        for (int nearMiss = 0; nearMiss < settings.nearMisses(); nearMiss++) {
            roundTrip(trip, Expectation.NEAR_MISS,
                    randomness.ratioBetween(settings.nearMissRatioFrom(), settings.nearMissRatioTo()));
        }
        for (int blindSpot = 0; blindSpot < settings.blindSpots(); blindSpot++) {
            throughAThirdAccount(trip);
        }
        for (int blindSpot = 0; blindSpot < settings.slowBlindSpots(); blindSpot++) {
            roundTrip(trip, SuspiciousPattern.SLOW_ROUND_TRIP, Expectation.EXPECTED_MISS,
                    randomness.ratioBetween(settings.returnedRatioFrom(), settings.returnedRatioTo()),
                    delay(settings.slowDelayFrom(), settings.slowDelayTo(), randomness));
        }
    }

    private void roundTrip(Trip trip, Expectation expectation, BigDecimal returnedRatio) {
        roundTrip(trip, SuspiciousPattern.ROUND_TRIP, expectation, returnedRatio,
                delay(settings.returnDelayFrom(), settings.returnDelayTo(), trip.randomness()));
    }

    private void roundTrip(Trip trip, SuspiciousPattern pattern, Expectation expectation, BigDecimal returnedRatio,
                           Duration returnDelay) {
        SyntheticAccount subject = trip.activeAccounts().takeSubject(trip.randomness());
        SyntheticAccount other = trip.activeAccounts().counterpartOf(subject, trip.randomness());
        Instant sentAt = trip.period().momentLeaving(settings.slowDelayTo(), trip.randomness());
        BigDecimal amount = trip.randomness().amountBetween(settings.amountFrom(), settings.amountTo());
        TransferPosting sent = trip.bank().transfer(subject, other, amount, sentAt);
        TransferPosting back = trip.bank().transfer(other, subject, amount.multiply(returnedRatio),
                sentAt.plus(returnDelay));
        trip.bank().label(pattern, expectation, subject, List.of(sent, back));
    }

    private void throughAThirdAccount(Trip trip) {
        SyntheticAccount subject = trip.activeAccounts().takeSubject(trip.randomness());
        SyntheticAccount second = trip.activeAccounts().counterpartOf(subject, trip.randomness());
        SyntheticAccount third = trip.activeAccounts().counterpartOf(second, trip.randomness());
        while (third.accountId().equals(subject.accountId())) {
            third = trip.activeAccounts().counterpartOf(second, trip.randomness());
        }
        Instant sentAt = trip.period().momentLeaving(settings.hopDelayTo().multipliedBy(HOPS_OF_A_CYCLE),
                trip.randomness());
        BigDecimal amount = trip.randomness().amountBetween(settings.amountFrom(), settings.amountTo());
        BigDecimal returned = amount.multiply(
                trip.randomness().ratioBetween(settings.returnedRatioFrom(), settings.returnedRatioTo()));
        Instant passedOnAt = sentAt.plus(delay(settings.hopDelayFrom(), settings.hopDelayTo(), trip.randomness()));
        Instant backAt = passedOnAt.plus(delay(settings.hopDelayFrom(), settings.hopDelayTo(), trip.randomness()));
        TransferPosting sent = trip.bank().transfer(subject, second, amount, sentAt);
        trip.bank().transfer(second, third, returned, passedOnAt);
        TransferPosting back = trip.bank().transfer(third, subject, returned, backAt);
        // A label names its subject's transfers only; the hop between the other two accounts is not the subject's.
        trip.bank().label(SuspiciousPattern.ROUND_TRIP_THROUGH_A_THIRD_ACCOUNT, Expectation.EXPECTED_MISS, subject,
                List.of(sent, back));
    }

    private static Duration delay(Duration from, Duration to, Randomness randomness) {
        return from.plus(randomness.upTo(to.minus(from)));
    }

    /** What every round trip of a run acts on. */
    private record Trip(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness) {
    }
}
