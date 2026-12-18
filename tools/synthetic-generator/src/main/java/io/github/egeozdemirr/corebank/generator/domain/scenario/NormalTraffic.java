package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Bank;
import io.github.egeozdemirr.corebank.generator.domain.Randomness;
import io.github.egeozdemirr.corebank.generator.domain.SimulatedPeriod;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticAccount;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Customers making everyday transfers to each other, from the warm-up before the period to its end. Not a
 * {@link Scenario}: it plays first and hands the accounts it keeps active to the patterns, which happen within the
 * period only.
 */
public final class NormalTraffic {

    private static final Duration DAY = Duration.ofDays(1);

    private final NormalTrafficSettings settings;

    public NormalTraffic(NormalTrafficSettings settings) {
        this.settings = settings;
    }

    public ActiveAccounts play(Bank bank, SimulatedPeriod period, Randomness randomness) {
        List<SyntheticAccount> established = new ArrayList<>();
        for (int customer = 0; customer < settings.customers(); customer++) {
            Instant openedAt = period.start().minus(settings.history()).plus(randomness.upTo(settings.history()));
            established.add(bank.openAccount(openedAt.isBefore(period.start()) ? openedAt
                    : period.start().minus(DAY)));
        }
        List<SyntheticAccount> everyone = new ArrayList<>(established);
        for (int customer = 0; customer < settings.newCustomers(); customer++) {
            everyone.add(bank.openAccount(randomness.within(period.start(), period.length())));
        }
        ActiveAccounts active = new ActiveAccounts(established);
        long warmUpDays = settings.warmUp().toDays();
        for (long day = warmUpDays; day > 0; day--) {
            transfersOn(period.start().minus(DAY.multipliedBy(day)), established, bank, active, randomness);
        }
        for (int day = 0; day < period.days(); day++) {
            transfersOn(period.day(day), everyone, bank, active, randomness);
        }
        return active;
    }

    private void transfersOn(Instant day, List<SyntheticAccount> accounts, Bank bank, ActiveAccounts active,
                             Randomness randomness) {
        for (SyntheticAccount source : accounts) {
            if (!randomness.chance(settings.dailyTransferPerMille())) {
                continue;
            }
            Instant occurredAt = randomness.within(day, DAY);
            if (occurredAt.isAfter(source.openedAt())) {
                bank.transfer(source, active.counterpartOf(source, randomness), amount(randomness), occurredAt);
            }
        }
    }

    private BigDecimal amount(Randomness randomness) {
        return randomness.chance(settings.largeTransferPerMille())
                ? randomness.amountBetween(settings.amountTo(), settings.largeAmountTo())
                : randomness.amountBetween(settings.amountFrom(), settings.amountTo());
    }
}
