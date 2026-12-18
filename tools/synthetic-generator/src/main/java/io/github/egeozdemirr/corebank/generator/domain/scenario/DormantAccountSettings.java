package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Settings;
import java.math.BigDecimal;
import java.time.Duration;

/**
 * A large transfer from an account that was quiet for a long time (R03).
 *
 * @param instances how many accounts show the pattern
 * @param nearMisses how many were quiet for only {@code nearMissQuiet}
 * @param quiet how long, at least, the account was quiet before the large transfer
 * @param nearMissQuiet how long a near miss was quiet; shorter than {@code quiet}
 * @param earlierTransfers how many small transfers the account made before it went quiet
 * @param earlierAmountTo largest of those
 * @param amountFrom smallest large transfer
 * @param amountTo largest large transfer
 * @param blindSpots how many accounts receive a large transfer after being quiet for {@code quiet} and keep it, a
 *                   blind spot
 */
public record DormantAccountSettings(int instances, int nearMisses, Duration quiet, Duration nearMissQuiet,
                                     int earlierTransfers, BigDecimal earlierAmountTo, BigDecimal amountFrom,
                                     BigDecimal amountTo, int blindSpots) {

    public DormantAccountSettings {
        Settings.notNegative(instances, "dormantAccount.instances");
        Settings.notNegative(nearMisses, "dormantAccount.nearMisses");
        Settings.positive(quiet, "dormantAccount.quiet");
        Settings.positive(nearMissQuiet, "dormantAccount.nearMissQuiet");
        if (nearMissQuiet.compareTo(quiet) >= 0) {
            throw new IllegalArgumentException("dormantAccount.nearMissQuiet must be shorter than quiet");
        }
        Settings.positive(earlierTransfers, "dormantAccount.earlierTransfers");
        Settings.positive(earlierAmountTo, "dormantAccount.earlierAmountTo");
        Settings.range(amountFrom, amountTo, "dormantAccount.amount");
        Settings.notNegative(blindSpots, "dormantAccount.blindSpots");
    }
}
