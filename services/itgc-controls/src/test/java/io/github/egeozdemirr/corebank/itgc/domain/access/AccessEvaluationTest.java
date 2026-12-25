package io.github.egeozdemirr.corebank.itgc.domain.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** ITGC-AR-01's tests, one breach at a time. */
class AccessEvaluationTest {

    private static final Instant SINCE = Instant.parse("2026-10-26T06:00:00Z");
    private static final Instant BEFORE = SINCE.minus(Duration.ofDays(300));
    private static final UseOfAccounts NOBODY_USED = use();

    private final AccessEvaluation evaluation = new AccessEvaluation(
            new HrRoster(List.of(new Employee("E1", "analyst", "AML analyst", EmploymentStatus.ACTIVE),
                    new Employee("E2", "leaver", "AML analyst", EmploymentStatus.LEFT))),
            new TitleRoles(Map.of("AML analyst", Set.of("AML_ANALYST")), Set.of("TRANSFER_CREATE")));

    @Test
    void whoWorksHereUsesTheAccountAndHoldsNoMore_isNoFinding() {
        Examination examination = evaluation.examine(List.of(staff("analyst", true, BEFORE, "AML_ANALYST"),
                customer("customer1", "TRANSFER_CREATE")), use("analyst"));

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.unavailableTests()).isEmpty();
        assertThat(examination.population().size()).isEqualTo(2);
        assertThat(examination.population().items().getFirst().facts()).containsEntry("title", "AML analyst")
                .containsEntry("employee", "E1").containsEntry("usedLately", "true");
    }

    /** Disabled or not: whoever enables it finds an account nobody answers for. */
    @Test
    void anAccountNobodyInTheListOwns_isAFinding() {
        assertThat(codesOf(staff("orphan", false, SINCE))).containsExactly("ACCOUNT_NOT_IN_HR");
    }

    @Test
    void aLeaversAccount_isAFindingUntilItIsDisabled() {
        assertThat(evaluation.examine(List.of(staff("leaver", true, SINCE)), NOBODY_USED).findings())
                .containsExactly(new Finding(AccessEvaluation.LEAVER_STILL_ENABLED, new Subject("leaver", "leaver"),
                        "E2"));
        assertThat(codesOf(staff("leaver", false, SINCE))).isEmpty();
    }

    @Test
    void everyRoleTheTitleDoesNotNeed_isAFinding() {
        assertThat(evaluation.examine(List.of(staff("analyst", true, SINCE, "AML_ANALYST", "TRANSFER_APPROVE",
                "AUDIT_READ")), NOBODY_USED).findings()).extracting(Finding::matter)
                .containsExactly("AUDIT_READ as AML analyst", "TRANSFER_APPROVE as AML analyst");
    }

    /** The customers' group is no way around the review: not for a customer's roles, nor for an employee. */
    @Test
    void theCustomersGroupHidesNothing() {
        assertThat(evaluation.examine(List.of(customer("customer1", "TRANSFER_CREATE", "AML_ANALYST")), NOBODY_USED)
                .findings()).extracting(Finding::matter).containsExactly("AML_ANALYST as CUSTOMER");
        assertThat(codesOf(customer("leaver"))).containsExactly("LEAVER_STILL_ENABLED", "UNUSED_ACCOUNT");
    }

    @Test
    void anAccountWithoutALoginInThePeriod_isAFinding() {
        assertThat(evaluation.examine(List.of(staff("analyst", true, BEFORE)), NOBODY_USED).findings())
                .containsExactly(new Finding(AccessEvaluation.UNUSED_ACCOUNT, new Subject("analyst", "analyst"),
                        "no login for 60d"));
    }

    @Test
    void newDisabledAndCustomersAccounts_mayGoUnused() {
        assertThat(codesOf(staff("analyst", true, SINCE))).isEmpty();
        assertThat(codesOf(staff("analyst", false, BEFORE))).isEmpty();
        assertThat(codesOf(customer("customer1"))).isEmpty();
    }

    /** Nobody knows who logged in: the one test has no answer, and the others stand. */
    @Test
    void withoutLogins_onlyTheOtherTestsAnswer() {
        Examination examination = evaluation.examine(
                List.of(staff("orphan", true, BEFORE), staff("analyst", true, BEFORE)),
                new UseOfAccounts.Unknown(UnavailableReason.OBSERVED_TOO_SHORT));

        assertThat(examination.findings()).extracting(Finding::code).containsExactly("ACCOUNT_NOT_IN_HR");
        assertThat(examination.unavailableTests()).containsExactly(
                new UnavailableTest(AccessEvaluation.UNUSED_ACCOUNT, UnavailableReason.OBSERVED_TOO_SHORT));
        assertThat(examination.population().items())
                .allSatisfy(item -> assertThat(item.facts()).containsEntry("usedLately", "UNKNOWN"));
    }

    @Test
    void anIncompleteList_isRefused() {
        Employee analyst = new Employee("E1", "analyst", "AML analyst", EmploymentStatus.ACTIVE);
        List<Employee> twice = List.of(analyst, analyst);
        List<Employee> none = List.of();

        assertThatThrownBy(() -> new HrRoster(twice)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HrRoster(none)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Employee("E1", " ", "AML analyst", EmploymentStatus.ACTIVE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theVersionsChangeWithTheContent() {
        Employee analyst = new Employee("E1", "analyst", "AML analyst", EmploymentStatus.ACTIVE);
        Employee left = new Employee("E1", "analyst", "AML analyst", EmploymentStatus.LEFT);

        assertThat(new HrRoster(List.of(analyst)).version()).hasSize(12)
                .isNotEqualTo(new HrRoster(List.of(left)).version());
        assertThat(new TitleRoles(Map.of("a", Set.of("R1", "R2")), Set.of()).version()).hasSize(12)
                .isNotEqualTo(new TitleRoles(Map.of("a", Set.of("R1")), Set.of()).version())
                .isNotEqualTo(new TitleRoles(Map.of("a", Set.of("R1", "R2")), Set.of("R3")).version());
    }

    private List<String> codesOf(PersonAccount person) {
        return evaluation.examine(List.of(person), NOBODY_USED).findings().stream().map(Finding::code).toList();
    }

    private static UseOfAccounts use(String... usedAccounts) {
        return new UseOfAccounts.Known(new UnusedAfter(Duration.ofDays(60)), SINCE, Set.of(usedAccounts));
    }

    private static PersonAccount staff(String login, boolean enabled, Instant createdAt, String... roles) {
        return person(login, enabled, createdAt, false, roles);
    }

    private static PersonAccount customer(String login, String... roles) {
        return person(login, true, BEFORE, true, roles);
    }

    private static PersonAccount person(String login, boolean enabled, Instant createdAt, boolean customer,
                                        String... roles) {
        return new PersonAccount(new UserAccount(new Subject(login, login), AccountKind.PERSON, enabled,
                Set.of(roles)), createdAt, customer);
    }
}
