package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Settings;
import java.math.BigDecimal;
import java.time.Duration;

/**
 * Money that passes through an account (R02), and money that passes through too slowly for the rule, which the
 * evaluation reports as a blind spot.
 *
 * @param instances how many accounts show the pattern
 * @param nearMisses how many send on only a small share of it, as soon
 * @param incomingFrom smallest incoming amount
 * @param incomingTo largest incoming amount
 * @param outgoingRatioFrom smallest share of it that leaves again
 * @param outgoingRatioTo largest share of it that leaves again, at most 1
 * @param maximumDelay how soon, at most, it leaves
 * @param nearMissRatioFrom smallest share a near miss sends on
 * @param nearMissRatioTo largest share a near miss sends on; below {@code outgoingRatioFrom}
 * @param blindSpots how many accounts pass the money on slowly
 * @param slowDelayFrom how soon, at least, slowly passed money leaves; longer than {@code maximumDelay}
 * @param slowDelayTo how late, at most, it leaves
 */
public record PassThroughSettings(int instances, int nearMisses, BigDecimal incomingFrom, BigDecimal incomingTo,
                                  BigDecimal outgoingRatioFrom, BigDecimal outgoingRatioTo, Duration maximumDelay,
                                  BigDecimal nearMissRatioFrom, BigDecimal nearMissRatioTo, int blindSpots,
                                  Duration slowDelayFrom, Duration slowDelayTo) {

    public PassThroughSettings {
        Settings.notNegative(instances, "passThrough.instances");
        Settings.notNegative(nearMisses, "passThrough.nearMisses");
        Settings.range(incomingFrom, incomingTo, "passThrough.incoming");
        Settings.ratioRange(outgoingRatioFrom, outgoingRatioTo, "passThrough.outgoingRatio");
        Settings.positive(maximumDelay, "passThrough.maximumDelay");
        Settings.ratioRange(nearMissRatioFrom, nearMissRatioTo, "passThrough.nearMissRatio");
        if (nearMissRatioTo.compareTo(outgoingRatioFrom) >= 0) {
            throw new IllegalArgumentException("passThrough.nearMissRatioTo must be below outgoingRatioFrom");
        }
        Settings.notNegative(blindSpots, "passThrough.blindSpots");
        Settings.positive(slowDelayFrom, "passThrough.slowDelayFrom");
        Settings.positive(slowDelayTo, "passThrough.slowDelayTo");
        if (slowDelayFrom.compareTo(maximumDelay) <= 0 || slowDelayTo.compareTo(slowDelayFrom) < 0) {
            throw new IllegalArgumentException(
                    "passThrough.slowDelayFrom must be longer than maximumDelay and not longer than slowDelayTo");
        }
    }
}
