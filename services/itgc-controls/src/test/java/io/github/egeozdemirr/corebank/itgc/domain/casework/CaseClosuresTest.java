package io.github.egeozdemirr.corebank.itgc.domain.casework;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep.CaseConclusion;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep.CaseRoles;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class CaseClosuresTest {

    private static final Instant NOW = Instant.parse("2026-12-20T12:00:00Z");
    private static final String REASON = "EXPECTED_ACTIVITY";
    private static final UUID CASE = UUID.randomUUID();

    private final CaseStep opened = step(1, CaseAction.OPENED, "opener", roles(null, null, null));
    private final CaseStep assigned = step(2, CaseAction.ASSIGNED, "opener", roles("analyst", null, null));
    private final CaseStep proposed =
            step(3, CaseAction.CLOSURE_PROPOSED, "analyst", roles("analyst", "analyst", null));

    @Test
    void aClosureBySomebodyElse_isNoFinding() {
        Examination examination = examine(opened, assigned, proposed, closing(4, "supervisor", REASON));

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.population().items()).singleElement().satisfies(item -> assertThat(item.facts())
                .containsEntry("closedBy", "supervisor").containsEntry("proposedBy", "analyst")
                .containsEntry("stepsBefore", "3").containsEntry("caseId", CASE.toString()));
    }

    /** Cases that are still open are not what the control is about. */
    @Test
    void aCaseWithoutAClosure_isNotInThePopulation() {
        assertThat(examine(opened, assigned, proposed).population().size()).isZero();
    }

    @Test
    void theProposer_mayNotApprove() {
        assertThat(codes(opened, assigned, proposed, closing(4, "analyst", REASON)))
                .containsExactly(CaseClosure.BY_PROPOSER);
    }

    @Test
    void theAssignee_mayNotApprove() {
        CaseStep byAssignee = new CaseStep(UUID.randomUUID(), CASE, 4, CaseAction.CLOSED, NOW, "assignee",
                roles("assignee", "analyst", "assignee"), because(REASON));

        assertThat(codes(opened, assigned, proposed, byAssignee)).containsExactly(CaseClosure.BY_ASSIGNEE);
    }

    /** At any time, not only at the end: whoever opened the case, wrote a note or once had it. */
    @Test
    void whoeverWorkedOnTheCaseEarlier_mayNotApprove() {
        assertThat(codes(opened, assigned, proposed, closing(4, "opener", REASON)))
                .containsExactly(CaseClosure.BY_WORKER);
        assertThat(codes(opened, step(2, CaseAction.ASSIGNED, "opener", roles("former", null, null)),
                closing(3, "former", REASON))).containsExactly(CaseClosure.BY_WORKER);
    }

    /** Sending a closure back is a decision too, and the one who did may take the next one. */
    @Test
    void whoeverSentAnEarlierClosureBack_mayApprove() {
        assertThat(codes(opened, assigned, proposed,
                step(4, CaseAction.CLOSURE_RETURNED, "supervisor", roles("analyst", null, null)),
                step(5, CaseAction.CLOSURE_PROPOSED, "analyst", roles("analyst", "analyst", null)),
                closing(6, "supervisor", REASON))).isEmpty();
    }

    @Test
    void aClosureWithoutReasonOrApprover_isAFinding() {
        CaseStep closing = new CaseStep(UUID.randomUUID(), CASE, 4, CaseAction.CLOSED, NOW, "somebody",
                roles("analyst", "analyst", null), CaseConclusion.NONE);

        assertThat(codes(opened, assigned, proposed, closing))
                .containsExactly(CaseClosure.WITHOUT_APPROVER, CaseClosure.WITHOUT_REASON);
        assertThat(codes(opened, assigned, proposed, closing(4, "supervisor", " ")))
                .containsExactly(CaseClosure.WITHOUT_REASON);
    }

    /** Without the first steps nobody can say who worked on the case. */
    @Test
    void stepsNobodySaw_areAFinding() {
        assertThat(examine(proposed, closing(4, "supervisor", REASON)).findings()).singleElement()
                .satisfies(finding -> {
                    assertThat(finding.code()).isEqualTo(CaseClosure.STEPS_NOT_SEEN);
                    assertThat(finding.matter()).isEqualTo("2 of 3 earlier steps");
                });
    }

    /** Another case's steps say nothing about this one. */
    @Test
    void casesAreJudgedApart() {
        CaseStep elsewhere = new CaseStep(UUID.randomUUID(), UUID.randomUUID(), 1, CaseAction.OPENED, NOW,
                "supervisor", roles(null, null, null), CaseConclusion.NONE);

        assertThat(codes(elsewhere, opened, assigned, proposed, closing(4, "supervisor", REASON))).isEmpty();
    }

    private static List<String> codes(CaseStep... steps) {
        return examine(steps).findings().stream().map(Finding::code).toList();
    }

    private static Examination examine(CaseStep... steps) {
        return CaseClosures.examine(Stream.of(steps).toList(), List.of());
    }

    private static CaseStep closing(int number, String approver, String reason) {
        return new CaseStep(UUID.randomUUID(), CASE, number, CaseAction.CLOSED, NOW, approver,
                roles("analyst", "analyst", approver), because(reason));
    }

    private static CaseStep step(int number, CaseAction action, String actor, CaseRoles roles) {
        return new CaseStep(UUID.randomUUID(), CASE, number, action, NOW, actor, roles, CaseConclusion.NONE);
    }

    private static CaseConclusion because(String reason) {
        return new CaseConclusion(Optional.of(CaseOutcome.FALSE_POSITIVE), Optional.of(reason));
    }

    private static CaseRoles roles(String assignedTo, String proposedBy, String closedBy) {
        return new CaseRoles(Optional.ofNullable(assignedTo), Optional.ofNullable(proposedBy),
                Optional.ofNullable(closedBy));
    }
}
