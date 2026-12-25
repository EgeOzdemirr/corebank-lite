package io.github.egeozdemirr.corebank.itgc.domain.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import io.github.egeozdemirr.corebank.itgc.domain.exception.ErrorCategory;
import io.github.egeozdemirr.corebank.itgc.support.TestReviews;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The rules of the access review, the first of them that nobody decides on their own access. */
class AccessReviewTest {

    private final AccessReview review = TestReviews.opened(TestReviews.NOW);

    @Test
    void nobodyDecidesOnTheAccountTheyAreLoggedInWith() {
        assertRefused(() -> TestReviews.decision(TestReviews.REVIEWER, ReviewVerdict.KEEP, TestReviews.REVIEWER),
                "OWN_ACCESS", ErrorCategory.FORBIDDEN);
    }

    /** The accounts differ, the person does not. */
    @Test
    void norOnAnotherAccountOfTheirs() {
        AccessDecision onTheSecond = TestReviews.decision(TestReviews.REVIEWERS_SECOND_ACCOUNT, ReviewVerdict.KEEP,
                TestReviews.REVIEWER);
        AccessDecision withTheSecond = TestReviews.decision(TestReviews.REVIEWER, ReviewVerdict.KEEP,
                TestReviews.REVIEWERS_SECOND_ACCOUNT);

        assertRefused(() -> TestReviews.decided(review, onTheSecond), "OWN_ACCESS", ErrorCategory.FORBIDDEN);
        assertRefused(() -> TestReviews.decided(review, withTheSecond), "OWN_ACCESS", ErrorCategory.FORBIDDEN);
    }

    @Test
    void aColleagueDecides() {
        AccessDecision decision = TestReviews.decision(TestReviews.APPROVER, ReviewVerdict.KEEP,
                TestReviews.OTHER_REVIEWER);

        assertThat(TestReviews.decided(review, decision).decisionOn(TestReviews.APPROVER)).hasValue(decision);
        assertThat(review.decisionOn(TestReviews.APPROVER)).as("the review itself does not change").isEmpty();
    }

    /** Two reviewers could vouch for each other, so neither decides on the other: information security does. */
    @Test
    void aReviewersAccessIsForInformationSecurityOnly() {
        AccessDecision byAColleague = TestReviews.decision(TestReviews.REVIEWER, ReviewVerdict.KEEP,
                TestReviews.OTHER_REVIEWER);
        AccessDecision independent = TestReviews.decision(TestReviews.REVIEWER, ReviewVerdict.KEEP,
                TestReviews.SECURITY_OFFICER);

        assertRefused(() -> TestReviews.decided(review, byAColleague), "INDEPENDENT_APPROVAL_REQUIRED",
                ErrorCategory.FORBIDDEN);
        assertThat(TestReviews.decided(review, independent).decisionOn(TestReviews.REVIEWER)).hasValue(independent);
    }

    @Test
    void everybodyElsesAccess_isForTheReviewers() {
        AccessDecision decision = TestReviews.decision(TestReviews.APPROVER, ReviewVerdict.KEEP,
                TestReviews.SECURITY_OFFICER);

        assertRefused(() -> TestReviews.decided(review, decision), "CONTROL_REVIEWER_REQUIRED",
                ErrorCategory.FORBIDDEN);
    }

    /** A role given or taken away since the opening gives no duty, and both roles together are not independent. */
    @Test
    void theDutyFollowsFromTheRolesThenAndNow() {
        AccessDecision byAColleague = TestReviews.decision(TestReviews.REVIEWER, ReviewVerdict.KEEP,
                TestReviews.OTHER_REVIEWER);
        AccessDecision independent = TestReviews.decision(TestReviews.REVIEWER, ReviewVerdict.KEEP,
                TestReviews.SECURITY_OFFICER);

        assertRefused(() -> review.decide(byAColleague, Set.of("INFOSEC_OFFICER")),
                "INDEPENDENT_APPROVAL_REQUIRED", ErrorCategory.FORBIDDEN);
        for (Set<String> rolesNow : List.of(Set.of("AUDIT_READ"), Set.of("INFOSEC_OFFICER", "ITGC_REVIEWER"))) {
            assertRefused(() -> review.decide(independent, rolesNow), "INDEPENDENT_APPROVAL_REQUIRED",
                    ErrorCategory.FORBIDDEN);
        }
    }

    /** Whether the access is their own cannot be told of somebody nobody knows. */
    @ParameterizedTest
    @ValueSource(strings = {TestReviews.ORPHAN, "id-hired-after-the-opening"})
    void aReviewerWhoIsNoEmployeeInTheReview_isRefused(String reviewer) {
        AccessDecision decision = TestReviews.decision(TestReviews.APPROVER, ReviewVerdict.KEEP, reviewer);

        assertRefused(() -> TestReviews.decided(review, decision), "REVIEWER_NOT_IN_REVIEW", ErrorCategory.FORBIDDEN);
    }

    @Test
    void aDecisionIsFinal() {
        AccessReview decided = TestReviews.decided(review, TestReviews.decision(TestReviews.APPROVER,
                ReviewVerdict.REMOVE, TestReviews.REVIEWER));
        AccessDecision again = TestReviews.decision(TestReviews.APPROVER, ReviewVerdict.KEEP,
                TestReviews.OTHER_REVIEWER);

        assertRefused(() -> TestReviews.decided(decided, again), "ALREADY_DECIDED", ErrorCategory.CONFLICT);
    }

    @Test
    void anAccountOutsideTheReview_isNotFound() {
        AccessDecision customer = TestReviews.decision("id-customer1", ReviewVerdict.KEEP, TestReviews.REVIEWER);

        assertRefused(() -> TestReviews.decided(review, customer), "ACCOUNT_NOT_IN_REVIEW", ErrorCategory.NOT_FOUND);
    }

    @Test
    void aReplacedReview_takesNoMoreDecisions() {
        AccessReview replaced = new AccessReview(review.id(), review.openedBy(), review.openedAt(),
                review.accounts(), List.of(), true);
        AccessDecision late = TestReviews.decision(TestReviews.APPROVER, ReviewVerdict.KEEP, TestReviews.REVIEWER);

        assertThat(replaced.status()).isEqualTo(ReviewStatus.SUPERSEDED);
        assertRefused(() -> TestReviews.decided(replaced, late), "ACCESS_REVIEW_SUPERSEDED", ErrorCategory.CONFLICT);
    }

    /** It takes a reviewer, a colleague for the reviewer's second account, and information security for both. */
    @Test
    void theReviewIsCompleteOnceEveryAccountIsDecided() {
        AccessReview unfinished = review;
        for (String account : List.of(TestReviews.APPROVER, TestReviews.ORPHAN, TestReviews.SECURITY_OFFICER)) {
            unfinished = keep(unfinished, account, TestReviews.REVIEWER);
        }
        unfinished = keep(unfinished, TestReviews.REVIEWERS_SECOND_ACCOUNT, TestReviews.OTHER_REVIEWER);
        unfinished = keep(unfinished, TestReviews.REVIEWER, TestReviews.SECURITY_OFFICER);
        assertThat(unfinished.status()).isEqualTo(ReviewStatus.OPEN);

        assertThat(keep(unfinished, TestReviews.OTHER_REVIEWER, TestReviews.SECURITY_OFFICER).status())
                .isEqualTo(ReviewStatus.COMPLETED);
    }

    private static AccessReview keep(AccessReview review, String accountId, String reviewer) {
        return TestReviews.decided(review, TestReviews.decision(accountId, ReviewVerdict.KEEP, reviewer));
    }

    @Test
    void everybodyButOrdinaryCustomersIsReviewed() {
        assertThat(review.accounts()).extracting(account -> account.subject().name())
                .containsExactly("reviewer1", "reviewer1-old", "reviewer2", "checker1", "orphan", "security1");

        PersonAccount customerWithMore = TestReviews.person("customer3", true, "TRANSFER_CREATE", "AUDIT_READ");
        assertThat(TestReviews.SCOPE.accountsOf(List.of(customerWithMore))).hasSize(1);
        UUID id = UUID.randomUUID();
        List<ReviewedAccount> nobody = List.of();
        assertThatThrownBy(() -> AccessReview.opened(id, TestReviews.REVIEWER, TestReviews.NOW, nobody))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"too short", "         x          ", "call 0532 123 45 67 about this",
        "the account of 12345678901", "TR33 0006 1005 1978 6457 8413 26 is theirs"})
    void aReasonSaysSomethingAndHoldsNoPersonalNumber(String text) {
        assertRefused(() -> new ReviewReason(text), "INVALID_REASON", ErrorCategory.RULE_VIOLATION);
    }

    @Test
    void aReasonIsHiddenInLogs() {
        assertThat(new ReviewReason("  agreed on 2026-12-24 in review 7 ").text())
                .isEqualTo("agreed on 2026-12-24 in review 7");
        assertThat(TestReviews.decision(TestReviews.APPROVER, ReviewVerdict.KEEP, TestReviews.REVIEWER).toString())
                .doesNotContain(TestReviews.REASON.text());
    }

    /** Done once the account is disabled or none of the roles the reviewer saw is left. */
    @Test
    void aRemovalIsOutstandingUntilSomebodyDidIt() {
        RecommendedRemoval removal = new RecommendedRemoval(review.id(), TestReviews.APPROVER,
                Set.of("TRANSFER_APPROVE", "AUDIT_READ"));
        RecommendedRemoval ofAnAccountWithoutRoles = new RecommendedRemoval(review.id(), TestReviews.APPROVER,
                Set.of());

        assertThat(removal.isOutstandingFor(TestReviews.person("checker1", false, "AUDIT_READ"))).isTrue();
        assertThat(removal.isOutstandingFor(TestReviews.person("checker1", false))).isFalse();
        assertThat(removal.isOutstandingFor(TestReviews.person("checker2", false, "AUDIT_READ"))).isFalse();
        assertThat(ofAnAccountWithoutRoles.isOutstandingFor(TestReviews.person("checker1", false))).isTrue();
    }

    private static void assertRefused(ThrowingCallable request, String errorCode, ErrorCategory category) {
        assertThatThrownBy(request).isInstanceOfSatisfying(AccessReviewException.class, refused -> {
            assertThat(refused.errorCode()).isEqualTo(errorCode);
            assertThat(refused.category()).isEqualTo(category);
        });
    }
}
