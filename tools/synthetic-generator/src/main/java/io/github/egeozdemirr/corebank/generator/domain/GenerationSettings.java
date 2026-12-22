package io.github.egeozdemirr.corebank.generator.domain;

import io.github.egeozdemirr.corebank.generator.domain.scenario.DormantAccountSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.NewAccountSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.NormalTrafficSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.PassThroughSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.RoundTripSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.SanctionedPartySettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.StructuringSettings;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Everything a run depends on. The same settings give the same events and labels, byte for byte (ADR-0028).
 *
 * @param seed the seed of every random choice
 * @param start the first day of normal traffic; fixed, so that a run never depends on when it happens
 * @param days how many days of normal traffic
 * @param maximumPublicationLag how long after it occurred an event is published, at most
 */
public record GenerationSettings(long seed, Instant start, int days, Duration maximumPublicationLag,
                                 BankSettings bank, NormalTrafficSettings normal, StructuringSettings structuring,
                                 PassThroughSettings passThrough, DormantAccountSettings dormantAccount,
                                 NewAccountSettings newAccount, RoundTripSettings roundTrip,
                                 SanctionedPartySettings sanctionedParty) {

    public GenerationSettings {
        Objects.requireNonNull(start, "start");
        Settings.positive(days, "days");
        Settings.positive(maximumPublicationLag, "maximumPublicationLag");
        Objects.requireNonNull(bank, "bank");
        Objects.requireNonNull(normal, "normal");
        Objects.requireNonNull(structuring, "structuring");
        Objects.requireNonNull(passThrough, "passThrough");
        Objects.requireNonNull(dormantAccount, "dormantAccount");
        Objects.requireNonNull(newAccount, "newAccount");
        Objects.requireNonNull(roundTrip, "roundTrip");
        Objects.requireNonNull(sanctionedParty, "sanctionedParty");
    }

    public SimulatedPeriod period() {
        return new SimulatedPeriod(start, days);
    }
}
