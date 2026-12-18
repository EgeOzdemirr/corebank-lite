package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Bank;
import io.github.egeozdemirr.corebank.generator.domain.Expectation;
import io.github.egeozdemirr.corebank.generator.domain.Randomness;
import io.github.egeozdemirr.corebank.generator.domain.SimulatedPeriod;
import io.github.egeozdemirr.corebank.generator.domain.SuspiciousPattern;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticAccount;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.TransferPosting;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Splits a large sum into transfers just under the approval threshold, so that none needs a checker (R01). Its near
 * misses make one transfer fewer. Its blind spots get past the rule on purpose: the same transfers a day or more apart,
 * split among one customer's accounts, or further below the threshold.
 */
public final class Structuring implements Scenario {

    private final StructuringSettings settings;

    public Structuring(StructuringSettings settings) {
        this.settings = settings;
    }

    @Override
    public void play(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness) {
        Parts parts = new Parts(bank, period, activeAccounts, randomness);
        for (int instance = 0; instance < settings.instances(); instance++) {
            parts.withinADay(SuspiciousPattern.STRUCTURING, Expectation.SUSPICIOUS, settings.transfers(),
                    settings.bandFrom(), settings.bandTo());
        }
        for (int nearMiss = 0; nearMiss < settings.nearMisses(); nearMiss++) {
            parts.withinADay(SuspiciousPattern.STRUCTURING, Expectation.NEAR_MISS, settings.nearMissTransfers(),
                    settings.bandFrom(), settings.bandTo());
        }
        for (int blindSpot = 0; blindSpot < settings.blindSpots(); blindSpot++) {
            parts.overALongerWindow();
            parts.acrossAccounts();
            parts.withinADay(SuspiciousPattern.STRUCTURING_BELOW_THE_BAND, Expectation.EXPECTED_MISS,
                    settings.transfers(), settings.belowBandFrom(), settings.belowBandTo());
        }
    }

    /** One run's ways of structuring, each taking a subject of its own among the active accounts. */
    private final class Parts {

        private final Bank bank;
        private final SimulatedPeriod period;
        private final ActiveAccounts activeAccounts;
        private final Randomness randomness;

        Parts(Bank bank, SimulatedPeriod period, ActiveAccounts activeAccounts, Randomness randomness) {
            this.bank = bank;
            this.period = period;
            this.activeAccounts = activeAccounts;
            this.randomness = randomness;
        }

        void withinADay(SuspiciousPattern pattern, Expectation expectation, int transfers, BigDecimal ratioFrom,
                        BigDecimal ratioTo) {
            SyntheticAccount subject = activeAccounts.takeSubject(randomness);
            Instant start = period.momentLeaving(settings.within(), randomness);
            List<TransferPosting> postings = new ArrayList<>();
            for (int transfer = 0; transfer < transfers; transfer++) {
                postings.add(transfer(subject, randomness.within(start, settings.within()), ratioFrom, ratioTo));
            }
            bank.label(pattern, expectation, subject, postings);
        }

        void overALongerWindow() {
            SyntheticAccount subject = activeAccounts.takeSubject(randomness);
            Instant start = period.momentLeaving(settings.spreadInterval().multipliedBy(settings.transfers()),
                    randomness);
            List<TransferPosting> postings = new ArrayList<>();
            for (int transfer = 0; transfer < settings.transfers(); transfer++) {
                postings.add(transfer(subject, start.plus(settings.spreadInterval().multipliedBy(transfer)),
                        settings.bandFrom(), settings.bandTo()));
            }
            bank.label(SuspiciousPattern.STRUCTURING_OVER_A_LONGER_WINDOW, Expectation.EXPECTED_MISS, subject,
                    postings);
        }

        /**
         * The customer opened the other accounts some weeks earlier, so none of them is new or quiet: what gets past
         * R01 here is the split alone. The transfers take the accounts in turn.
         */
        void acrossAccounts() {
            SyntheticAccount subject = activeAccounts.takeSubject(randomness);
            Instant start = period.momentLeaving(settings.within(), randomness);
            List<SyntheticAccount> accounts = new ArrayList<>(List.of(subject));
            for (int other = 1; other < settings.splitAccounts(); other++) {
                accounts.add(bank.openAnotherAccount(subject, start.minus(settings.splitAccountsOpenedBefore())));
            }
            List<TransferPosting> postings = new ArrayList<>();
            for (int transfer = 0; transfer < settings.transfers(); transfer++) {
                postings.add(transfer(accounts.get(transfer % accounts.size()),
                        randomness.within(start, settings.within()), settings.bandFrom(), settings.bandTo()));
            }
            bank.label(SuspiciousPattern.STRUCTURING_ACROSS_ACCOUNTS, Expectation.EXPECTED_MISS, subject, postings);
        }

        private TransferPosting transfer(SyntheticAccount source, Instant occurredAt, BigDecimal ratioFrom,
                                         BigDecimal ratioTo) {
            return bank.transfer(source, activeAccounts.counterpartOf(source, randomness),
                    bank.approvalThreshold().multiply(randomness.ratioBetween(ratioFrom, ratioTo)), occurredAt);
        }
    }
}
