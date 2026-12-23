package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.PROPOSED_AT;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.VALIDITY_DAYS;
import static io.github.egeozdemirr.corebank.aml.support.TestWhitelist.bySupervisor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.support.TestWhitelist;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Maker-checker of the whitelist (ADR-0031, K15): who may do what to an entry, and when it applies. */
class WhitelistEntryTest {

    private static final Instant DECIDED_AT = PROPOSED_AT.plusSeconds(600);
    private static final Instant END = DECIDED_AT.plus(Duration.ofDays(VALIDITY_DAYS));
    private final WhitelistEntry proposed = TestWhitelist.proposed();

    @Test
    void aProposal_appliesToNothingAndHasNoEnd() {
        assertThat(proposed.isInForce(PROPOSED_AT)).isFalse();
        assertThat(proposed.endsAt()).isEmpty();
        assertThat(proposed.latestAction().by()).isEqualTo(ANALYST);
    }

    @Test
    void anApprovedEntry_appliesUntilItsValidityEnds() {
        WhitelistEntry approved = proposed.approve(bySupervisor(DECIDED_AT));

        assertThat(approved.isInForce(DECIDED_AT)).isTrue();
        assertThat(approved.isInForce(END.minusNanos(1))).isTrue();
        assertThat(approved.isInForce(END)).isFalse();
        assertThat(approved.endsAt()).contains(END);
        assertThat(approved.latestAction()).isEqualTo(bySupervisor(DECIDED_AT));
    }

    @Test
    void nobodyDecidesOnTheirOwnProposal() {
        StaffAction own = new StaffAction(ANALYST, DECIDED_AT);

        assertThatThrownBy(() -> proposed.approve(own)).isInstanceOf(WhitelistSelfDecisionException.class);
        assertThatThrownBy(() -> proposed.reject(own)).isInstanceOf(WhitelistSelfDecisionException.class);
    }

    @Test
    void aDecidedEntry_isNotDecidedAgain() {
        WhitelistEntry approved = proposed.approve(bySupervisor(DECIDED_AT));
        WhitelistEntry rejected = proposed.reject(bySupervisor(DECIDED_AT));

        assertThat(rejected.endsAt()).contains(DECIDED_AT);
        assertThatThrownBy(() -> approved.reject(bySupervisor(DECIDED_AT)))
                .isInstanceOf(WhitelistConflictException.class);
        assertThatThrownBy(() -> rejected.approve(bySupervisor(DECIDED_AT)))
                .isInstanceOf(WhitelistConflictException.class);
    }

    @Test
    void aRevokedEntry_endsAtOnce_andKeepsItsApproval() {
        WhitelistEntry approved = proposed.approve(bySupervisor(DECIDED_AT));
        Instant revokedAt = DECIDED_AT.plusSeconds(60);

        WhitelistEntry revoked = approved.revoke(bySupervisor(revokedAt));

        assertThat(revoked.isInForce(revokedAt)).isFalse();
        assertThat(revoked.endsAt()).contains(revokedAt);
        assertThat(revoked.decided()).isEqualTo(approved.decided());
        assertThat(revoked.latestAction().at()).isEqualTo(revokedAt);
    }

    @Test
    void onlyAnEntryInForce_isRevoked() {
        WhitelistEntry approved = proposed.approve(bySupervisor(DECIDED_AT));

        assertThatThrownBy(() -> proposed.revoke(bySupervisor(DECIDED_AT)))
                .isInstanceOf(WhitelistConflictException.class);
        assertThatThrownBy(() -> approved.revoke(bySupervisor(END))).isInstanceOf(WhitelistConflictException.class);
    }

    @Test
    void actionsThatDoNotFitTheStatus_areRefused() {
        assertThatIllegalArgumentException().isThrownBy(() -> new WhitelistEntry(proposed.id(), proposed.subject(),
                proposed.reason(), proposed.validity(), WhitelistStatus.APPROVED, proposed.proposed(),
                Optional.empty(), Optional.empty()));
        assertThatIllegalArgumentException().isThrownBy(() -> new WhitelistEntry(proposed.id(), proposed.subject(),
                proposed.reason(), proposed.validity(), WhitelistStatus.REVOKED, proposed.proposed(),
                Optional.of(bySupervisor(DECIDED_AT)), Optional.empty()));
    }
}
