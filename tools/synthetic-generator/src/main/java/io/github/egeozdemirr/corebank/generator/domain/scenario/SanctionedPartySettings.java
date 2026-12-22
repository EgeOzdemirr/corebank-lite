package io.github.egeozdemirr.corebank.generator.domain.scenario;

import io.github.egeozdemirr.corebank.generator.domain.Settings;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * R05's pattern (ADR-0031): accounts opened for a listed party, under one of {@code listedNames} (spellings of names on
 * the synthetic sanctions lists), each paid once within {@code within} of opening; and near misses, accounts under one
 * of {@code nearMissNames}, which share a word with a listed name and name someone else.
 */
public record SanctionedPartySettings(int instances, int nearMisses, List<String> listedNames,
                                      List<String> nearMissNames, Duration within, BigDecimal amountFrom,
                                      BigDecimal amountTo) {

    public SanctionedPartySettings {
        Settings.notNegative(instances, "sanctionedParty.instances");
        Settings.notNegative(nearMisses, "sanctionedParty.nearMisses");
        listedNames = List.copyOf(Objects.requireNonNull(listedNames, "sanctionedParty.listedNames"));
        nearMissNames = List.copyOf(Objects.requireNonNull(nearMissNames, "sanctionedParty.nearMissNames"));
        if (listedNames.isEmpty() || nearMissNames.isEmpty()) {
            throw new IllegalArgumentException("sanctionedParty needs listed names and near-miss names");
        }
        Settings.positive(within, "sanctionedParty.within");
        Settings.range(amountFrom, amountTo, "sanctionedParty.amount");
    }
}
