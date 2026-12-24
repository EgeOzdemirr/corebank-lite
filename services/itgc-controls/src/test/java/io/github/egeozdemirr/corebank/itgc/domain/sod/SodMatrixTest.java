package io.github.egeozdemirr.corebank.itgc.domain.sod;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What a version of the matrix accepts, and that its text does not depend on how the file orders it. */
class SodMatrixTest {

    private static final RoleConflict MAKER_CHECKER = conflict("TRANSFER_CREATE", "TRANSFER_APPROVE");
    private static final RoleConflict REVIEWER_ADMIN = conflict("USER_ADMIN", "ITGC_REVIEWER");
    private static final List<RoleName> SERVICE_ROLES = roles("OB_TPP", "LEDGER_POSTING");

    @Test
    void theOrderInTheFileChangesNothing() {
        SodMatrix oneWay = new SodMatrix(1, List.of(MAKER_CHECKER, REVIEWER_ADMIN), SERVICE_ROLES);
        SodMatrix otherWay = new SodMatrix(1, List.of(conflict("ITGC_REVIEWER", "USER_ADMIN"),
                conflict("TRANSFER_APPROVE", "TRANSFER_CREATE")), SERVICE_ROLES.reversed());

        assertThat(otherWay).isEqualTo(oneWay);
        assertThat(otherWay.canonicalText()).isEqualTo(oneWay.canonicalText()).isEqualTo("""
                conflict=ITGC_REVIEWER,USER_ADMIN: a reason
                conflict=TRANSFER_APPROVE,TRANSFER_CREATE: a reason
                service-role=LEDGER_POSTING
                service-role=OB_TPP""");
    }

    @Test
    void aMatrixNeedsAConflict() {
        assertThatIllegalArgumentException().isThrownBy(() -> new SodMatrix(1, List.of(), SERVICE_ROLES));
    }

    @Test
    void aVersionIsPositive() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SodMatrix(0, List.of(MAKER_CHECKER), SERVICE_ROLES));
    }

    /** Written twice with two reasons, only one of them could hold. */
    @Test
    void aPairIsNamedOnce() {
        RoleConflict again = new RoleConflict(MAKER_CHECKER.roles().reversed(), "another reason");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SodMatrix(1, List.of(MAKER_CHECKER, again), SERVICE_ROLES));
    }

    @Test
    void aServiceRoleIsNamedOnce_andInNoConflict() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new SodMatrix(1, List.of(MAKER_CHECKER), roles("OB_TPP", "OB_TPP")));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new SodMatrix(1, List.of(conflict("OB_TPP", "USER_ADMIN")), SERVICE_ROLES));
    }

    @Test
    void aConflictIsBetweenTwoDifferentRoles() {
        assertThatIllegalArgumentException().isThrownBy(() -> conflict("USER_ADMIN", "USER_ADMIN"));
        assertThatIllegalArgumentException().isThrownBy(() -> new RoleConflict(roles("USER_ADMIN"), "a reason"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "two\nlines"})
    void aConflictNeedsAReasonOfOneLine(String reason) {
        List<RoleName> pair = MAKER_CHECKER.roles();

        assertThatIllegalArgumentException().isThrownBy(() -> new RoleConflict(pair, reason));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "user_admin", "USER ADMIN", "USER_ADMIN\n", "_USER", "USER,ADMIN"})
    void aRoleNameIsWrittenAsKeycloakHasIt(String name) {
        assertThatIllegalArgumentException().isThrownBy(() -> new RoleName(name));
    }

    private static RoleConflict conflict(String first, String second) {
        return new RoleConflict(roles(first, second), "a reason");
    }

    private static List<RoleName> roles(String... names) {
        return List.of(names).stream().map(RoleName::new).toList();
    }
}
