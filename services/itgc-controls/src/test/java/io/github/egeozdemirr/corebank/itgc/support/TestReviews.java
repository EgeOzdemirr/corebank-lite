package io.github.egeozdemirr.corebank.itgc.support;

import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.access.Employee;
import io.github.egeozdemirr.corebank.itgc.domain.access.EmploymentStatus;
import io.github.egeozdemirr.corebank.itgc.domain.access.HrRoster;
import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import io.github.egeozdemirr.corebank.itgc.domain.access.TitleRoles;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewReason;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewScope;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewVerdict;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Two reviewers, one of them with a second account, an approver, an account nobody owns, and two customers. */
public final class TestReviews {

    public static final Instant NOW = Instant.parse("2026-12-25T06:00:00Z");
    public static final String REVIEWER = "id-reviewer1";
    public static final String REVIEWERS_SECOND_ACCOUNT = "id-reviewer1-old";
    public static final String OTHER_REVIEWER = "id-reviewer2";
    public static final String APPROVER = "id-checker1";
    public static final String ORPHAN = "id-orphan";
    public static final ReviewReason REASON = new ReviewReason("needed for the daily approvals");
    public static final ReviewScope SCOPE = new ReviewScope(new HrRoster(List.of(
            employee("E1", "reviewer1"), employee("E1", "reviewer1-old"), employee("E2", "reviewer2"),
            employee("E3", "checker1"))), new TitleRoles(Map.of(), Set.of("TRANSFER_CREATE")));

    private TestReviews() {
    }

    public static List<PersonAccount> people() {
        return List.of(person("reviewer1", false, "ITGC_REVIEWER"), person("reviewer1-old", false),
                person("reviewer2", false, "ITGC_REVIEWER"), person("checker1", false, "TRANSFER_APPROVE"),
                person("orphan", false, "AUDIT_READ"), person("customer1", true, "TRANSFER_CREATE"),
                person("customer2", true));
    }

    public static PersonAccount person(String login, boolean customer, String... roles) {
        return new PersonAccount(new UserAccount(new Subject("id-" + login, login), AccountKind.PERSON, true,
                Set.of(roles)), NOW, customer);
    }

    public static AccessReview opened(Instant openedAt) {
        return AccessReview.opened(UUID.randomUUID(), REVIEWER, openedAt, SCOPE.accountsOf(people()));
    }

    public static AccessDecision decision(String accountId, ReviewVerdict verdict, String decidedBy) {
        return new AccessDecision(accountId, verdict, REASON, decidedBy, NOW);
    }

    private static Employee employee(String employeeId, String login) {
        return new Employee(employeeId, login, "some title", EmploymentStatus.ACTIVE);
    }
}
