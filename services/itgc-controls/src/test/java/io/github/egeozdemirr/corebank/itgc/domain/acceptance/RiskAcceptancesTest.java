package io.github.egeozdemirr.corebank.itgc.domain.acceptance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.control.AcceptedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** When an accepted risk covers a finding, and when it does not. */
class RiskAcceptancesTest {

    private static final ControlId CONTROL = new ControlId("ITGC-CM-01");
    private static final String CODE = "NO_INDEPENDENT_APPROVAL";
    private static final LocalDate DAY = LocalDate.parse("2027-01-15");
    private static final AcceptancePeriod PERIOD = new AcceptancePeriod(LocalDate.parse("2026-12-25"),
            LocalDate.parse("2027-06-30"), LocalDate.parse("2027-03-31"));
    private static final Subject CHANGE = new Subject("sha", "#1");
    private static final Finding FINDING = new Finding(CODE, CHANGE, "opened by author");
    private static final Set<CompensatingControl> VERIFIED = Set.of(CompensatingControl.REQUIRED_CI_CHECKS,
            CompensatingControl.SONARCLOUD_QUALITY_GATE);

    private final RiskAcceptances acceptances = new RiskAcceptances(1, List.of(acceptance("RA-2026-001", CODE)));

    /** The declared control is no part of the decision: nothing could tell whether it holds. */
    @Test
    void aFindingInScope_whoseVerifiedControlsHold_isCovered() {
        assertThat(covering(FINDING, VERIFIED, DAY)).containsExactly(new AcceptedFinding(FINDING, "RA-2026-001"));
    }

    @ParameterizedTest
    @EnumSource(value = CompensatingControl.class, names = "AI_REVIEW_OWNER_APPROVAL", mode = EnumSource.Mode.EXCLUDE)
    void oneVerifiedControlThatFails_leavesTheFindingOpen(CompensatingControl failed) {
        Set<CompensatingControl> others = EnumSet.copyOf(VERIFIED);
        others.remove(failed);

        assertThat(covering(FINDING, others, DAY)).isEmpty();
        assertThat(acceptances.covering(CONTROL, List.of(FINDING), Map.of(), DAY)).isEmpty();
    }

    /** An author who approved the change is another finding, which nobody accepted; so is another control's. */
    @Test
    void whatNobodyAccepted_staysOpen() {
        assertThat(covering(new Finding("SELF_APPROVED", CHANGE, "opened by author"), VERIFIED, DAY)).isEmpty();
        assertThat(acceptances.covering(new ControlId("ITGC-SOD-01"), List.of(FINDING), Map.of(CHANGE, VERIFIED),
                DAY)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"2026-12-24, NOT_YET_IN_FORCE", "2026-12-25, IN_FORCE", "2027-06-30, IN_FORCE", "2027-07-01, EXPIRED"})
    void itCountsFromItsFirstToItsLastDay(LocalDate day, AcceptanceState state) {
        boolean inForce = state == AcceptanceState.IN_FORCE;

        assertThat(covering(FINDING, VERIFIED, day)).hasSize(inForce ? 1 : 0);
        assertThat(acceptances.idsInForceOn(day)).hasSize(inForce ? 1 : 0);
        assertThat(factsOn(day)).containsEntry("state", state.name())
                .containsEntry("coveredFindings", inForce ? "1" : "0")
                .containsEntry("openFindings", inForce ? "0" : "1");
    }

    @ParameterizedTest
    @CsvSource({"2027-03-31, false", "2027-04-01, true"})
    void theReportSaysWhenItsReviewIsOverdue(LocalDate day, String overdue) {
        assertThat(factsOn(day)).containsEntry("reviewOverdue", overdue).containsEntry("state", "IN_FORCE")
                .containsEntry("owner", "owner").containsEntry("nextReview", "2027-03-31")
                .containsEntry("verifiedCompensatingControls", "REQUIRED_CI_CHECKS, SONARCLOUD_QUALITY_GATE")
                .containsEntry("declaredCompensatingControls", "AI_REVIEW_OWNER_APPROVAL");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " "})
    void aMissingField_isRefused(String missing) {
        Set<CompensatingControl> controls = Set.of(CompensatingControl.REQUIRED_CI_CHECKS);
        Set<CompensatingControl> none = Set.of();

        assertRefused(() -> new RiskAcceptance(missing, CONTROL, CODE, "s", "o", "r", controls, PERIOD));
        assertRefused(() -> new RiskAcceptance("RA-2026-001", CONTROL, missing, "s", "o", "r", controls, PERIOD));
        assertRefused(() -> new RiskAcceptance("RA-2026-001", CONTROL, CODE, missing, "o", "r", controls, PERIOD));
        assertRefused(() -> new RiskAcceptance("RA-2026-001", CONTROL, CODE, "s", missing, "r", controls, PERIOD));
        assertRefused(() -> new RiskAcceptance("RA-2026-001", CONTROL, CODE, "s", "o", missing, controls, PERIOD));
        assertRefused(() -> new RiskAcceptance("RA-2026-001", CONTROL, CODE, "s", "o", "r", none, PERIOD));
    }

    /** Without an end it would be accepted for good. */
    @Test
    void aMissingOrImpossibleDate_isRefused() {
        LocalDate later = DAY.plusDays(1);

        assertThatThrownBy(() -> new AcceptancePeriod(null, later, DAY)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new AcceptancePeriod(DAY, null, DAY)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new AcceptancePeriod(DAY, later, null)).isInstanceOf(NullPointerException.class);
        assertRefused(() -> new AcceptancePeriod(DAY, DAY, later));
        assertRefused(() -> new AcceptancePeriod(later, later, DAY));
    }

    @Test
    void twoAcceptancesOfOneRiskOrWithOneId_areRefused() {
        RiskAcceptance first = acceptance("RA-2026-001", CODE);
        List<RiskAcceptance> oneRisk = List.of(first, acceptance("RA-2026-002", CODE));
        List<RiskAcceptance> oneId = List.of(first, acceptance("RA-2026-001", "SELF_APPROVED"));
        List<RiskAcceptance> none = List.of();

        assertRefused(() -> new RiskAcceptances(1, oneRisk));
        assertRefused(() -> new RiskAcceptances(1, oneId));
        assertRefused(() -> new RiskAcceptances(0, none));
    }

    private List<AcceptedFinding> covering(Finding finding, Set<CompensatingControl> holding, LocalDate day) {
        return acceptances.covering(CONTROL, List.of(finding), Map.of(CHANGE, holding), day);
    }

    private Map<String, String> factsOn(LocalDate day) {
        return acceptances.asEvidence(CONTROL, List.of(FINDING), covering(FINDING, VERIFIED, day), day).getFirst()
                .item().facts();
    }

    private static RiskAcceptance acceptance(String id, String code) {
        return new RiskAcceptance(id, CONTROL, code, "scope", "owner", "rationale",
                EnumSet.allOf(CompensatingControl.class), PERIOD);
    }

    private static void assertRefused(ThrowingCallable creation) {
        assertThatThrownBy(creation).isInstanceOf(IllegalArgumentException.class);
    }
}
