package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WhitelistValuesTest {

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "system:aml-retention"})
    void aStaffId_isAUsers(String value) {
        assertThatIllegalArgumentException().isThrownBy(() -> new StaffId(value));
    }

    @Test
    void theRules_boundTheValidity_andSayWhichNotesAreDue() {
        WhitelistRules rules = new WhitelistRules(new WhitelistValidity(365), Duration.ofDays(10));
        Instant now = Instant.parse("2026-12-21T08:00:00Z");

        rules.requireAllowed(new WhitelistValidity(365));
        assertThatThrownBy(() -> rules.requireAllowed(new WhitelistValidity(366)))
                .isInstanceOf(InvalidWhitelistProposalException.class);
        assertThat(rules.notesDueForEntriesEndedBy(now)).isEqualTo(Instant.parse("2026-12-11T08:00:00Z"));
        assertThatIllegalArgumentException().isThrownBy(() -> new WhitelistValidity(0));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new WhitelistRules(new WhitelistValidity(1), Duration.ZERO));
    }
}
