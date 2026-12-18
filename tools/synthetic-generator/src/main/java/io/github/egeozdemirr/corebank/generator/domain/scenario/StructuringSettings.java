package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Settings;
import java.math.BigDecimal;
import java.time.Duration;

/**
 * Several transfers just under the approval threshold (R01), and the ways around the rule that the evaluation reports
 * as blind spots.
 *
 * @param instances how many accounts show the pattern
 * @param nearMisses how many accounts make {@code nearMissTransfers} such transfers within the same time instead
 * @param transfers how many transfers each pattern, and each blind spot, makes
 * @param within how close together the pattern's transfers are
 * @param nearMissTransfers how many transfers a near miss makes; fewer than {@code transfers}
 * @param bandFrom lowest amount, as a ratio of the approval threshold
 * @param bandTo highest amount, as a ratio of the approval threshold; at most 1, so no checker is needed
 * @param blindSpots how many instances of each blind spot
 * @param spreadInterval how far apart the transfers of structuring over a longer window are
 * @param splitAccounts among how many of one customer's accounts structuring across accounts splits the transfers
 * @param splitAccountsOpenedBefore how long before its first transfer the customer opened the other accounts
 * @param belowBandFrom lowest amount of structuring below the band, as a ratio of the approval threshold
 * @param belowBandTo highest amount of structuring below the band; below {@code bandFrom}
 */
public record StructuringSettings(int instances, int nearMisses, int transfers, Duration within,
                                  int nearMissTransfers, BigDecimal bandFrom, BigDecimal bandTo, int blindSpots,
                                  Duration spreadInterval, int splitAccounts, Duration splitAccountsOpenedBefore,
                                  BigDecimal belowBandFrom, BigDecimal belowBandTo) {

    public StructuringSettings {
        Settings.notNegative(instances, "structuring.instances");
        Settings.notNegative(nearMisses, "structuring.nearMisses");
        Settings.positive(transfers, "structuring.transfers");
        Settings.positive(within, "structuring.within");
        Settings.positive(nearMissTransfers, "structuring.nearMissTransfers");
        if (nearMissTransfers >= transfers) {
            throw new IllegalArgumentException("structuring.nearMissTransfers must be fewer than transfers");
        }
        Settings.ratioRange(bandFrom, bandTo, "structuring.band");
        Settings.notNegative(blindSpots, "structuring.blindSpots");
        Settings.positive(spreadInterval, "structuring.spreadInterval");
        Settings.positive(splitAccounts, "structuring.splitAccounts");
        Settings.positive(splitAccountsOpenedBefore, "structuring.splitAccountsOpenedBefore");
        Settings.ratioRange(belowBandFrom, belowBandTo, "structuring.belowBand");
        if (belowBandTo.compareTo(bandFrom) >= 0) {
            throw new IllegalArgumentException("structuring.belowBandTo must be below bandFrom");
        }
    }
}
