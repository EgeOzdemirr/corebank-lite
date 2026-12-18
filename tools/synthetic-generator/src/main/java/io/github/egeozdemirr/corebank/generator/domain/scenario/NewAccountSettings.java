package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Settings;
import java.math.BigDecimal;
import java.time.Duration;

/**
 * A large transfer soon after an account was opened (R04).
 *
 * @param instances how many accounts show the pattern
 * @param nearMisses how many make it only after {@code nearMissAfter}
 * @param within how soon after opening, at most, the transfer comes
 * @param nearMissAfter how long after opening a near miss makes it; longer than {@code within}
 * @param amountFrom smallest large transfer
 * @param amountTo largest large transfer
 * @param blindSpots how many accounts receive a large transfer within {@code within} of opening and keep it, a
 *                   blind spot
 */
public record NewAccountSettings(int instances, int nearMisses, Duration within, Duration nearMissAfter,
                                 BigDecimal amountFrom, BigDecimal amountTo, int blindSpots) {

    public NewAccountSettings {
        Settings.notNegative(instances, "newAccount.instances");
        Settings.notNegative(nearMisses, "newAccount.nearMisses");
        Settings.positive(within, "newAccount.within");
        Settings.positive(nearMissAfter, "newAccount.nearMissAfter");
        if (nearMissAfter.compareTo(within) <= 0) {
            throw new IllegalArgumentException("newAccount.nearMissAfter must be longer than within");
        }
        Settings.range(amountFrom, amountTo, "newAccount.amount");
        Settings.notNegative(blindSpots, "newAccount.blindSpots");
    }
}
