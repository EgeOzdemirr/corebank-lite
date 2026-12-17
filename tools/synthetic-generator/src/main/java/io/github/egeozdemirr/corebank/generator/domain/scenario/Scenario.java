package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Bank;
import io.github.egeozdemirr.corebank.generator.domain.Randomness;
import io.github.egeozdemirr.corebank.generator.domain.SimulatedPeriod;

/** One kind of behaviour the synthetic bank shows during the period: normal traffic or a labelled pattern. */
public interface Scenario {

    void play(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness);
}
