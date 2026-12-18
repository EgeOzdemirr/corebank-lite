package io.github.egeozdemirr.corebank.aml.infrastructure.party;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.party.PartyHoldTooShortException;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** The service refuses to start with a hold the rules in force outgrow (ADR-0030). */
class PartyHoldConfigTest {

    @Test
    void theConfiguredHoldOutlastsTheRulesInForce() {
        assertThat(new PartyHoldConfig().partyHold(properties(Duration.ofHours(48)), TestRules.firstVersions())
                .hold()).isEqualTo(Duration.ofHours(48));
    }

    /** The first versions' longest window is R06's 32 hours; with 12 hours' allowance and a minute, 44h is too short. */
    @Test
    void aHoldTheLongestRuleWindowOutgrows_stopsTheStart() {
        assertThatThrownBy(() -> new PartyHoldConfig().partyHold(properties(Duration.ofHours(44)),
                TestRules.firstVersions())).isInstanceOf(PartyHoldTooShortException.class);
    }

    private static PartyHoldProperties properties(Duration hold) {
        return new PartyHoldProperties(hold, Duration.ofHours(12), Duration.ofMinutes(1), Duration.ofSeconds(30),
                Duration.ofMinutes(10), 500);
    }
}
