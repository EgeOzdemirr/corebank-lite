package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Settings;
import java.math.BigDecimal;
import java.time.Duration;

/**
 * Money that goes to another account and comes back from it (R06), and two ways back the evaluation reports as blind
 * spots: through a third account, and later than the rule's window.
 *
 * @param instances how many accounts show the pattern
 * @param nearMisses how many get only a small share of it back, as soon
 * @param amountFrom smallest amount sent
 * @param amountTo largest amount sent
 * @param returnedRatioFrom smallest share of it that comes back
 * @param returnedRatioTo largest share of it that comes back, at most 1
 * @param returnDelayFrom how soon, at least, it comes back
 * @param returnDelayTo how late, at most, it comes back
 * @param nearMissRatioFrom smallest share a near miss gets back
 * @param nearMissRatioTo largest share a near miss gets back; below {@code returnedRatioFrom}
 * @param blindSpots how many accounts get it back through a third account
 * @param hopDelayFrom how soon, at least, each account of such a cycle passes the money on
 * @param hopDelayTo how late, at most, it passes it on
 * @param slowBlindSpots how many accounts get it back later than {@code returnDelayTo}
 * @param slowDelayFrom how soon, at least, slowly returned money comes back; longer than {@code returnDelayTo}
 * @param slowDelayTo how late, at most, it comes back
 */
public record RoundTripSettings(int instances, int nearMisses, BigDecimal amountFrom, BigDecimal amountTo,
                                BigDecimal returnedRatioFrom, BigDecimal returnedRatioTo, Duration returnDelayFrom,
                                Duration returnDelayTo, BigDecimal nearMissRatioFrom, BigDecimal nearMissRatioTo,
                                int blindSpots, Duration hopDelayFrom, Duration hopDelayTo, int slowBlindSpots,
                                Duration slowDelayFrom, Duration slowDelayTo) {

    public RoundTripSettings {
        Settings.notNegative(instances, "roundTrip.instances");
        Settings.notNegative(nearMisses, "roundTrip.nearMisses");
        Settings.range(amountFrom, amountTo, "roundTrip.amount");
        Settings.ratioRange(returnedRatioFrom, returnedRatioTo, "roundTrip.returnedRatio");
        delays(returnDelayFrom, returnDelayTo, "roundTrip.returnDelay");
        Settings.ratioRange(nearMissRatioFrom, nearMissRatioTo, "roundTrip.nearMissRatio");
        if (nearMissRatioTo.compareTo(returnedRatioFrom) >= 0) {
            throw new IllegalArgumentException("roundTrip.nearMissRatioTo must be below returnedRatioFrom");
        }
        Settings.notNegative(blindSpots, "roundTrip.blindSpots");
        delays(hopDelayFrom, hopDelayTo, "roundTrip.hopDelay");
        Settings.notNegative(slowBlindSpots, "roundTrip.slowBlindSpots");
        delays(slowDelayFrom, slowDelayTo, "roundTrip.slowDelay");
        if (slowDelayFrom.compareTo(returnDelayTo) <= 0) {
            throw new IllegalArgumentException("roundTrip.slowDelayFrom must be longer than returnDelayTo");
        }
    }

    private static void delays(Duration from, Duration to, String name) {
        Settings.positive(from, name + "From");
        Settings.positive(to, name + "To");
        if (to.compareTo(from) < 0) {
            throw new IllegalArgumentException(name + "To must not be shorter than " + name + "From");
        }
    }
}
