package io.github.egeozdemirr.corebank.aml.domain.party;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class PartyHoldTest {

    private static final Duration DAY = Duration.ofHours(24);
    private static final Duration MINUTE = Duration.ofMinutes(1);

    @Test
    void aHoldLongerThanTheWindowTheAllowanceAndTheInterval_isAccepted() {
        assertThatCode(() -> new PartyHold(Duration.ofHours(48), Duration.ofHours(12)).requireLongerThan(DAY, MINUTE))
                .doesNotThrowAnyException();
    }

    /** A rule window made longer must not silently drop the parties of its alerts. */
    @Test
    void aHoldThatALongerRuleWindowOutgrows_isRefused() {
        PartyHold hold = new PartyHold(Duration.ofHours(48), Duration.ofHours(12));

        assertThatThrownBy(() -> hold.requireLongerThan(Duration.ofHours(36), MINUTE))
                .isInstanceOf(PartyHoldTooShortException.class)
                .hasMessageContaining("PT48H").hasMessageContaining("PT48H1M");
        assertThatThrownBy(() -> new PartyHold(DAY.plus(MINUTE), Duration.ZERO).requireLongerThan(DAY, MINUTE))
                .isInstanceOf(PartyHoldTooShortException.class);
    }

    @Test
    void theHoldMustBePositive_andTheAllowanceNotNegative() {
        assertThatIllegalArgumentException().isThrownBy(() -> new PartyHold(Duration.ZERO, Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> new PartyHold(DAY, Duration.ofHours(-1)));
    }
}
