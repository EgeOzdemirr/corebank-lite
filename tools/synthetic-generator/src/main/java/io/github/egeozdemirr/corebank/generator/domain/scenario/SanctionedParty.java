package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Bank;
import io.github.egeozdemirr.corebank.generator.domain.Expectation;
import io.github.egeozdemirr.corebank.generator.domain.Randomness;
import io.github.egeozdemirr.corebank.generator.domain.SimulatedPeriod;
import io.github.egeozdemirr.corebank.generator.domain.SuspiciousPattern;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticAccount;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * A listed party holds an account and is paid into it (R05, ADR-0031): the opening and the payment both name the
 * party, so each is an alert. A near miss is the same under a name that only shares a word with a listed one. The
 * names come from the settings; the generator knows nothing of the lists themselves.
 */
public final class SanctionedParty implements Scenario {

    private static final Duration SECOND = Duration.ofSeconds(1);

    private final SanctionedPartySettings settings;

    public SanctionedParty(SanctionedPartySettings settings) {
        this.settings = settings;
    }

    @Override
    public void play(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness) {
        for (int instance = 0; instance < settings.instances(); instance++) {
            open(bank, period, activeAccounts, randomness, randomness.pick(settings.listedNames()),
                    Expectation.SUSPICIOUS);
        }
        for (int nearMiss = 0; nearMiss < settings.nearMisses(); nearMiss++) {
            open(bank, period, activeAccounts, randomness, randomness.pick(settings.nearMissNames()),
                    Expectation.NEAR_MISS);
        }
    }

    private void open(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness,
                      String holderName, Expectation expectation) {
        Instant openedAt = period.momentLeaving(settings.within(), randomness);
        SyntheticAccount party = bank.openAccount(openedAt, holderName);
        SyntheticAccount payer = activeAccounts.counterpartOf(party, randomness);
        Instant paidAt = openedAt.plus(SECOND).plus(randomness.upTo(settings.within().minus(SECOND)));
        List<SyntheticEvent> events = List.of(bank.openingOf(party), bank.transfer(payer, party,
                randomness.amountBetween(settings.amountFrom(), settings.amountTo()), paidAt));
        bank.label(SuspiciousPattern.SANCTIONED_PARTY, expectation, party, events);
    }
}
