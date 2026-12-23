package io.github.egeozdemirr.corebank.aml.domain.casework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class PartyRetentionTest {

    private static final Duration SHORT = Duration.ofDays(90);
    private static final Duration LONG = Duration.ofDays(2922);

    @Test
    void onlyAFalsePositive_isKeptShort() {
        PartyRetention retention = new PartyRetention(SHORT, LONG);

        assertThat(retention.after(ClosureOutcome.FALSE_POSITIVE)).isEqualTo(SHORT);
        assertThat(retention.after(ClosureOutcome.TRUE_POSITIVE_NO_REPORT)).isEqualTo(LONG);
        assertThat(retention.after(ClosureOutcome.STR_DRAFTED)).isEqualTo(LONG);
    }

    @Test
    void noPeriod_orATruePositiveErasedFirst_isRefused() {
        assertThatThrownBy(() -> new PartyRetention(Duration.ZERO, LONG)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PartyRetention(LONG, SHORT)).isInstanceOf(IllegalArgumentException.class);
    }
}
