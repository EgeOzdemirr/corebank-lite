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
import java.util.ArrayList;
import java.util.List;

/** Splits a large sum into transfers just under the approval threshold, so that none needs a checker (R01). */
public final class Structuring implements Scenario {

    private final StructuringSettings settings;

    public Structuring(StructuringSettings settings) {
        this.settings = settings;
    }

    @Override
    public void play(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness) {
        for (int instance = 0; instance < settings.instances(); instance++) {
            structure(bank, period, activeAccounts, randomness, Expectation.SUSPICIOUS);
        }
        for (int nearMiss = 0; nearMiss < settings.nearMisses(); nearMiss++) {
            structure(bank, period, activeAccounts, randomness, Expectation.NEAR_MISS);
        }
    }

    private void structure(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness,
                           Expectation expectation) {
        SyntheticAccount subject = activeAccounts.takeSubject(randomness);
        Duration span = expectation == Expectation.SUSPICIOUS ? settings.within()
                : settings.nearMissInterval().multipliedBy(settings.transfers());
        Instant start = period.momentLeaving(span, randomness);
        List<TransferPosting> postings = new ArrayList<>();
        for (int transfer = 0; transfer < settings.transfers(); transfer++) {
            Instant occurredAt = expectation == Expectation.SUSPICIOUS ? randomness.within(start, settings.within())
                    : start.plus(settings.nearMissInterval().multipliedBy(transfer));
            postings.add(bank.transfer(subject, activeAccounts.counterpartOf(subject, randomness),
                    bank.approvalThreshold().multiply(randomness.ratioBetween(settings.bandFrom(),
                            settings.bandTo())), occurredAt));
        }
        bank.label(SuspiciousPattern.STRUCTURING, expectation, subject, postings);
    }
}
