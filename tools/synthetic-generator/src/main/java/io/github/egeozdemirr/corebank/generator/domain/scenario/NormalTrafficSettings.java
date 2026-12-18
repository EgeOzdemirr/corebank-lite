package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Settings;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Objects;

/**
 * Everyday traffic that no rule should flag.
 *
 * @param customers how many customers, one account each, were open before the period
 * @param history how long before the period they were opened, at most
 * @param newCustomers how many open their account during the period
 * @param dailyTransferPerMille the chance, per thousand, that an account makes a transfer on a given day
 * @param amountFrom smallest everyday amount
 * @param amountTo largest everyday amount
 * @param largeTransferPerMille the chance, per thousand, that an everyday transfer is a larger one (rent, a car)
 * @param largeAmountTo largest of those
 * @param warmUp how long before the period the customers already made their everyday transfers, so that an account
 *               in use has a recent history when the period starts, as it would in a real ledger
 */
public record NormalTrafficSettings(int customers, Duration history, int newCustomers, int dailyTransferPerMille,
                                    BigDecimal amountFrom, BigDecimal amountTo, int largeTransferPerMille,
                                    BigDecimal largeAmountTo, Duration warmUp) {

    public NormalTrafficSettings {
        Settings.positive(customers, "normal.customers");
        Settings.positive(history, "normal.history");
        Settings.notNegative(newCustomers, "normal.newCustomers");
        Settings.positive(dailyTransferPerMille, "normal.dailyTransferPerMille");
        Settings.range(amountFrom, amountTo, "normal.amount");
        Settings.notNegative(largeTransferPerMille, "normal.largeTransferPerMille");
        Objects.requireNonNull(warmUp, "normal.warmUp");
        if (warmUp.isNegative() || warmUp.compareTo(history) > 0) {
            throw new IllegalArgumentException("normal.warmUp must be from zero to history");
        }
        Settings.range(amountTo, largeAmountTo, "normal.largeAmountTo");
    }
}
