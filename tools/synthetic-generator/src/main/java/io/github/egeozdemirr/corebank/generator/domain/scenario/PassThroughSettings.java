package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Settings;
import java.math.BigDecimal;
import java.time.Duration;

/**
 * Money that passes through an account (R02).
 *
 * @param instances how many accounts show the pattern
 * @param nearMisses how many send the money on only after {@code nearMissDelay}
 * @param incomingFrom smallest incoming amount
 * @param incomingTo largest incoming amount
 * @param outgoingRatioFrom smallest share of it that leaves again
 * @param outgoingRatioTo largest share of it that leaves again, at most 1
 * @param maximumDelay how soon, at most, it leaves
 * @param nearMissDelay how late a near miss sends it
 */
public record PassThroughSettings(int instances, int nearMisses, BigDecimal incomingFrom, BigDecimal incomingTo,
                                  BigDecimal outgoingRatioFrom, BigDecimal outgoingRatioTo, Duration maximumDelay,
                                  Duration nearMissDelay) {

    public PassThroughSettings {
        Settings.notNegative(instances, "passThrough.instances");
        Settings.notNegative(nearMisses, "passThrough.nearMisses");
        Settings.range(incomingFrom, incomingTo, "passThrough.incoming");
        Settings.ratioRange(outgoingRatioFrom, outgoingRatioTo, "passThrough.outgoingRatio");
        Settings.positive(maximumDelay, "passThrough.maximumDelay");
        Settings.positive(nearMissDelay, "passThrough.nearMissDelay");
        if (nearMissDelay.compareTo(maximumDelay) <= 0) {
            throw new IllegalArgumentException("passThrough.nearMissDelay must be longer than maximumDelay");
        }
    }
}
