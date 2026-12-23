package io.github.egeozdemirr.corebank.aml.domain.casework;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.ANALYST;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.COLLEAGUE;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.SUPERVISOR;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.alertOn;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.by;
import static io.github.egeozdemirr.corebank.aml.support.TestCasework.sanctionsAlertOn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** What may become of an alert (ADR-0032): dismissed by one person, or into a case, and never both. */
class TriagedAlertTest {

    private final TriagedAlert fresh = alertOn(account());

    @Test
    void aNewAlert_isDismissed_andStaysDismissedWhenUpheld() {
        Dismissal dismissal = fresh.dismiss(DismissalReason.EXPECTED_ACTIVITY, by(ANALYST), true);
        TriagedAlert upheld = with(dismissal.reviewed(ReviewVerdict.UPHELD, by(SUPERVISOR)));

        assertThat(fresh.status()).isEqualTo(AlertStatus.NEW);
        assertThat(with(dismissal).status()).isEqualTo(AlertStatus.DISMISSED);
        assertThat(upheld.status()).isEqualTo(AlertStatus.DISMISSED);
        assertRefused(() -> upheld.dismiss(DismissalReason.DATA_ERROR, by(ANALYST), false), "ALERT_ALREADY_DISMISSED");
        assertRefused(upheld::requireNew, "ALERT_ALREADY_DISMISSED");
    }

    @Test
    void anOverturnedDismissal_leavesOnlyTheCase() {
        TriagedAlert overturned = with(fresh.dismiss(DismissalReason.KNOWN_COUNTERPARTY, by(ANALYST), true)
                .reviewed(ReviewVerdict.OVERTURNED, by(SUPERVISOR)));

        assertThat(overturned.status()).isEqualTo(AlertStatus.NEW);
        overturned.requireNew();
        assertRefused(() -> overturned.dismiss(DismissalReason.DATA_ERROR, by(COLLEAGUE), false),
                "DISMISSAL_OVERTURNED");
    }

    @Test
    void aSanctionsAlert_isNeverDismissedByOnePerson() {
        TriagedAlert sanctions = sanctionsAlertOn(account(), "SDN-1001");

        assertRefused(() -> sanctions.dismiss(DismissalReason.DATA_ERROR, by(ANALYST), false),
                "SANCTIONS_ALERT_NEEDS_CASE");
    }

    @Test
    void anAlertInACase_staysThere() {
        TriagedAlert inCase = new TriagedAlert(fresh.alert(), fresh.customer(), fresh.match(), Optional.empty(),
                Optional.of(new CaseId(UUID.randomUUID())));

        assertThat(inCase.status()).isEqualTo(AlertStatus.IN_CASE);
        assertRefused(() -> inCase.dismiss(DismissalReason.DATA_ERROR, by(ANALYST), false), "ALERT_ALREADY_IN_CASE");
    }

    @Test
    void aDismissal_isReviewedOnce_onlyIfSampled_andByAnotherPerson() {
        Dismissal sampled = fresh.dismiss(DismissalReason.DATA_ERROR, by(ANALYST), true);
        Dismissal unsampled = fresh.dismiss(DismissalReason.DATA_ERROR, by(ANALYST), false);
        Dismissal reviewed = sampled.reviewed(ReviewVerdict.UPHELD, by(SUPERVISOR));

        assertThat(sampled.latestAction()).isEqualTo(by(ANALYST));
        assertThat(reviewed.latestAction()).isEqualTo(by(SUPERVISOR));
        assertRefused(() -> sampled.reviewed(ReviewVerdict.UPHELD, by(ANALYST)), "DISMISSAL_SELF_REVIEW");
        assertRefused(() -> unsampled.reviewed(ReviewVerdict.UPHELD, by(SUPERVISOR)), "DISMISSAL_NOT_SAMPLED");
        assertRefused(() -> reviewed.reviewed(ReviewVerdict.OVERTURNED, by(SUPERVISOR)),
                "DISMISSAL_ALREADY_REVIEWED");
    }

    private TriagedAlert with(Dismissal dismissal) {
        return new TriagedAlert(fresh.alert(), fresh.customer(), fresh.match(), Optional.of(dismissal),
                Optional.empty());
    }

    private static void assertRefused(ThrowingCallable decision, String errorCode) {
        assertThatThrownBy(decision).isInstanceOfSatisfying(TriageRefusedException.class,
                refused -> assertThat(refused.errorCode()).isEqualTo(errorCode));
    }
}
