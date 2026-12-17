package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Settings;
import java.math.BigDecimal;
import java.time.Duration;

/**
 * Several transfers just under the approval threshold (R01).
 *
 * @param instances how many accounts show the pattern
 * @param nearMisses how many accounts make the same transfers spread over several days instead
 * @param transfers how many transfers each makes
 * @param within how close together the pattern's transfers are
 * @param nearMissInterval how far apart a near miss's transfers are
 * @param bandFrom lowest amount, as a ratio of the approval threshold
 * @param bandTo highest amount, as a ratio of the approval threshold; at most 1, so no checker is needed
 */
public record StructuringSettings(int instances, int nearMisses, int transfers, Duration within,
                                  Duration nearMissInterval, BigDecimal bandFrom, BigDecimal bandTo) {

    public StructuringSettings {
        Settings.notNegative(instances, "structuring.instances");
        Settings.notNegative(nearMisses, "structuring.nearMisses");
        Settings.positive(transfers, "structuring.transfers");
        Settings.positive(within, "structuring.within");
        Settings.positive(nearMissInterval, "structuring.nearMissInterval");
        Settings.ratioRange(bandFrom, bandTo, "structuring.band");
    }
}
