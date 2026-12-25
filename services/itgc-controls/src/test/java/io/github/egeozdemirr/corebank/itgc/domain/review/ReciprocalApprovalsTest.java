package io.github.egeozdemirr.corebank.itgc.domain.review;

import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.support.TestReviews;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Two people who approved each other are found, and nobody else is. */
class ReciprocalApprovalsTest {

    private static final StandingApproval SECOND_BY_FIRST = approval(TestReviews.OTHER_REVIEWER, "E2", "E1");

    @Test
    void twoWhoApprovedEachOther_areAFindingOnEveryAccountApprovedThatWay() {
        List<Finding> findings = findingsOf(SECOND_BY_FIRST, approval(TestReviews.REVIEWER, "E1", "E2"),
                approval(TestReviews.REVIEWERS_SECOND_ACCOUNT, "E1", "E2"));

        assertThat(findings).extracting(finding -> finding.subject().name())
                .containsExactlyInAnyOrder("reviewer1", "reviewer1-old", "reviewer2");
        assertThat(findings).allSatisfy(finding -> {
            assertThat(finding.code()).isEqualTo("RECIPROCAL_APPROVAL");
            assertThat(finding.matter()).as("the same on either side").isEqualTo("E1 and E2 approved each other");
        });
    }

    /** One way only, a circle of three, and an account nobody owns: each approval comes from somebody not in debt. */
    @Test
    void anythingElse_isNoFinding() {
        assertThat(findingsOf(SECOND_BY_FIRST)).isEmpty();
        assertThat(findingsOf(SECOND_BY_FIRST, approval(TestReviews.APPROVER, "E3", "E2"),
                approval(TestReviews.REVIEWER, "E1", "E3"))).isEmpty();
        assertThat(findingsOf(SECOND_BY_FIRST, approval(TestReviews.ORPHAN, null, "E2"))).isEmpty();
    }

    /** The other account may be gone since; the approval that came for it still stands on this one. */
    @Test
    void anAccountThatIsGone_isNotReportedItself() {
        assertThat(findingsOf(SECOND_BY_FIRST, approval("id-somebody-deleted", "E1", "E2")))
                .extracting(finding -> finding.subject().name()).containsExactly("reviewer2");
    }

    private static List<Finding> findingsOf(StandingApproval... approvals) {
        return new ReciprocalApprovals(List.of(approvals)).among(TestReviews.people());
    }

    private static StandingApproval approval(String accountId, String employeeId, String approvedBy) {
        return new StandingApproval(accountId, employeeId, approvedBy);
    }
}
