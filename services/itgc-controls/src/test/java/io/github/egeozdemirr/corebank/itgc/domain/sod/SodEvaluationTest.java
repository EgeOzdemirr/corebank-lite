package io.github.egeozdemirr.corebank.itgc.domain.sod;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** ITGC-SOD-01's test of accounts against a matrix. */
class SodEvaluationTest {

    private static final RoleName ANALYST = new RoleName("AML_ANALYST");
    private static final RoleName SUPERVISOR = new RoleName("AML_SUPERVISOR");
    private static final RoleName CREATE = new RoleName("TRANSFER_CREATE");
    private static final RoleName LEDGER = new RoleName("LEDGER_POSTING");

    private final SodEvaluation evaluation = new SodEvaluation(new SodMatrix(1, List.of(
            new RoleConflict(List.of(ANALYST, SUPERVISOR), "a reason"),
            new RoleConflict(List.of(ANALYST, CREATE), "a reason")), List.of(LEDGER)));

    @Test
    void accountsWithinTheMatrix_makeNoFinding_andAreAllInThePopulation() {
        Examination examination = evaluation.examine(List.of(
                person("analyst", ANALYST), person("customer", CREATE), person("nobody"), service("ledger", LEDGER)));

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.population().size()).isEqualTo(4);
    }

    @Test
    void everyConflictOfAnAccountIsAFindingOfItsOwn() {
        UserAccount account = person("everything", ANALYST, SUPERVISOR, CREATE);

        assertThat(evaluation.examine(List.of(account)).findings()).containsExactly(
                new Finding(SodEvaluation.CONFLICTING_ROLES, account.subject(), "AML_ANALYST + AML_SUPERVISOR"),
                new Finding(SodEvaluation.CONFLICTING_ROLES, account.subject(), "AML_ANALYST + TRANSFER_CREATE"));
    }

    /** Whoever enables the account again gives both roles back at once. */
    @Test
    void aDisabledAccountCounts() {
        UserAccount disabled = new UserAccount(new Subject("id", "left"), AccountKind.PERSON, false,
                Set.of(ANALYST.value(), SUPERVISOR.value()));

        assertThat(evaluation.examine(List.of(disabled)).findings()).hasSize(1);
        assertThat(disabled.asExaminedItem().facts()).containsEntry("enabled", "false")
                .containsEntry("realmRoles", "AML_ANALYST AML_SUPERVISOR");
    }

    @Test
    void aServiceRoleIsAFindingOnAPersonOnly() {
        UserAccount person = person("person", LEDGER);

        assertThat(evaluation.examine(List.of(person, service("service", LEDGER))).findings()).containsExactly(
                new Finding(SodEvaluation.SERVICE_ROLE_HELD_BY_PERSON, person.subject(), "LEDGER_POSTING"));
    }

    @Test
    void aServiceHoldingConflictingRolesIsAFindingToo() {
        assertThat(evaluation.examine(List.of(service("service", ANALYST, SUPERVISOR))).findings()).hasSize(1);
    }

    private static UserAccount person(String login, RoleName... roles) {
        return account(login, AccountKind.PERSON, roles);
    }

    private static UserAccount service(String login, RoleName... roles) {
        return account(login, AccountKind.SERVICE, roles);
    }

    private static UserAccount account(String login, AccountKind kind, RoleName... roles) {
        return new UserAccount(new Subject("id of " + login, login), kind, true,
                Set.copyOf(List.of(roles).stream().map(RoleName::value).toList()));
    }
}
