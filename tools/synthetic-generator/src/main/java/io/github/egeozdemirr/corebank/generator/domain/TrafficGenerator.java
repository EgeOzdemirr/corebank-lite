package io.github.egeozdemirr.corebank.generator.domain;

import io.github.egeozdemirr.corebank.generator.domain.scenario.ActiveAccounts;
import io.github.egeozdemirr.corebank.generator.domain.scenario.DormantAccount;
import io.github.egeozdemirr.corebank.generator.domain.scenario.NewAccount;
import io.github.egeozdemirr.corebank.generator.domain.scenario.NormalTraffic;
import io.github.egeozdemirr.corebank.generator.domain.scenario.PassThrough;
import io.github.egeozdemirr.corebank.generator.domain.scenario.RoundTrip;
import io.github.egeozdemirr.corebank.generator.domain.scenario.SanctionedParty;
import io.github.egeozdemirr.corebank.generator.domain.scenario.Scenario;
import io.github.egeozdemirr.corebank.generator.domain.scenario.Structuring;
import java.util.List;

/**
 * Plays normal traffic, then each pattern among it, and orders the result for publication. Each part draws from its
 * own split of the seed, so a change to one pattern's settings leaves the other parts' events as they were.
 */
public final class TrafficGenerator {

    public GeneratedTraffic generate(GenerationSettings settings, HolderNames names) {
        Randomness seed = new Randomness(settings.seed());
        Bank bank = new Bank(settings.bank(), seed.split(), names);
        SimulatedPeriod period = settings.period();
        ActiveAccounts activeAccounts = new NormalTraffic(settings.normal()).play(bank, period, seed.split());
        List<Scenario> patterns = List.of(new Structuring(settings.structuring()),
                new PassThrough(settings.passThrough()), new DormantAccount(settings.dormantAccount()),
                new NewAccount(settings.newAccount()), new RoundTrip(settings.roundTrip()));
        for (Scenario pattern : patterns) {
            pattern.play(bank, period, activeAccounts, seed.split());
        }
        // R05's pattern came last: it draws after the publication order, so the earlier patterns' traffic and the order
        // it is published in stayed as they were.
        Randomness publication = seed.split();
        new SanctionedParty(settings.sanctionedParty()).play(bank, period, activeAccounts, seed.split());
        PublicationOrder publicationOrder = new PublicationOrder(settings.maximumPublicationLag(), publication);
        return new GeneratedTraffic(publicationOrder.order(bank.events()), bank.labels());
    }
}
