package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.access.Employee;
import io.github.egeozdemirr.corebank.itgc.domain.access.EmploymentStatus;
import io.github.egeozdemirr.corebank.itgc.domain.access.HrRoster;
import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import io.github.egeozdemirr.corebank.itgc.domain.access.TitleRoles;
import io.github.egeozdemirr.corebank.itgc.domain.access.UnusedAfter;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import io.github.egeozdemirr.corebank.itgc.domain.review.RecommendedRemoval;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewScope;
import io.github.egeozdemirr.corebank.itgc.domain.review.StandingApproval;
import io.github.egeozdemirr.corebank.itgc.support.InMemoryAccessReviews;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Whether the logins on record can answer who uses an account at all. */
class AccessControlTest {

    private static final Instant NOW = Instant.parse("2026-12-25T06:00:00Z");
    private static final Duration PERIOD = Duration.ofDays(60);
    private static final HrRoster ROSTER = new HrRoster(List.of(
            new Employee("E1", "checker1", "Payments approver", EmploymentStatus.ACTIVE)));
    private static final TitleRoles TITLES = new TitleRoles(Map.of(), Set.of());
    private static final PersonAccount CHECKER = new PersonAccount(new UserAccount(new Subject("id-1", "checker1"),
            AccountKind.PERSON, true, Set.of()), NOW.minus(Duration.ofDays(400)), false);

    @Test
    void theRecordGoesBackFarEnough_theTestAnswers() {
        assertThat(examine(records(NOW.minus(PERIOD), false)).findings()).extracting(Finding::code)
                .containsExactly("UNUSED_ACCOUNT");
        assertThat(examine(records(NOW.minus(PERIOD), true)).findings()).isEmpty();
    }

    /** One second short of the period: whoever logged in before the record began would look unused, or used. */
    @Test
    void aShorterRecord_isNoAnswer() {
        assertNoAnswer(records(NOW.minus(PERIOD).plusSeconds(1), false), UnavailableReason.OBSERVED_TOO_SHORT);
    }

    @Test
    void noRecord_isNoAnswer() {
        assertNoAnswer(failing(UnavailableReason.NOT_RECORDED), UnavailableReason.NOT_RECORDED);
        assertNoAnswer(failing(UnavailableReason.ACCESS_REFUSED), UnavailableReason.ACCESS_REFUSED);
    }

    /** A reviewer's word removes nothing; the control finds what nobody did. */
    @Test
    void aRemovalNobodyCarriedOut_isAFinding() {
        UUID review = UUID.randomUUID();
        InMemoryAccessReviews reviews = new InMemoryAccessReviews();
        reviews.recommend(new RecommendedRemoval(review, CHECKER.id(), Set.of()));
        reviews.recommend(new RecommendedRemoval(review, "somebody-deleted", Set.of()));

        assertThat(control(records(NOW.minus(PERIOD), true), reviews).examine().findings()).containsExactly(
                new Finding("REVIEWED_ACCESS_NOT_REMOVED", CHECKER.account().subject(),
                        "removal decided in review " + review));
    }

    @Test
    void approvalsInReturn_areAFinding() {
        InMemoryAccessReviews reviews = new InMemoryAccessReviews();
        reviews.approve(new StandingApproval(CHECKER.id(), "E1", "E2"));
        reviews.approve(new StandingApproval("id-2", "E2", "E1"));

        assertThat(control(records(NOW.minus(PERIOD), true), reviews).examine().findings()).containsExactly(
                new Finding("RECIPROCAL_APPROVAL", CHECKER.account().subject(), "E1 and E2 approved each other"));
    }

    @Test
    void theBasisNamesTheListTheTitlesAndThePeriod() {
        assertThat(control(records(NOW, true)).definition().basis()).isEqualTo("hr-roster " + ROSTER.version()
                + " title-roles " + TITLES.version() + " unused-after 60d").matches("[a-z0-9 .-]{1,100}");
        assertThat(new UnusedAfter(Duration.ofSeconds(90)).inWords()).isEqualTo("pt1m30s");
        assertThatThrownBy(() -> new UnusedAfter(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    private static void assertNoAnswer(LoginRecords logins, UnavailableReason reason) {
        Examination examination = examine(logins);
        assertThat(examination.findings()).isEmpty();
        assertThat(examination.unavailableTests()).containsExactly(new UnavailableTest("UNUSED_ACCOUNT", reason));
    }

    private static Examination examine(LoginRecords logins) {
        return control(logins).examine();
    }

    private static AccessControl control(LoginRecords logins) {
        return control(logins, new InMemoryAccessReviews());
    }

    private static AccessControl control(LoginRecords logins, AccessReviews reviews) {
        return new AccessControl(new ReviewScope(ROSTER, TITLES), () -> List.of(CHECKER), logins, reviews,
                new UnusedAfter(PERIOD), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static LoginRecords records(Instant observedSince, boolean loggedIn) {
        return new LoginRecords() {
            @Override
            public Instant observedSince() {
                return observedSince;
            }

            @Override
            public boolean loggedInSince(String accountId, Instant since) {
                return loggedIn;
            }
        };
    }

    private static LoginRecords failing(UnavailableReason reason) {
        return new LoginRecords() {
            @Override
            public Instant observedSince() {
                throw new SourceUnavailableException(reason);
            }

            @Override
            public boolean loggedInSince(String accountId, Instant since) {
                throw new IllegalStateException("nobody asks without a record");
            }
        };
    }
}
