package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.AccountSystem;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.DeclaredAccount;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.PrivilegedAccount;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.PrivilegedAccountRegister;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.RoleChange;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PrivilegedAccountControlTest {

    private static final UserAccount ADMIN = new UserAccount(new Subject("id-1", "useradmin1"), AccountKind.PERSON,
            true, Set.of("USER_ADMIN"));

    private final PrivilegedAccountRegister register = new PrivilegedAccountRegister(List.of(
            declared(AccountSystem.KEYCLOAK, "useradmin1"), declared(AccountSystem.POSTGRESQL, "corebank")));
    private final PrivilegedAccountSource realm = () -> List.of(observed(AccountSystem.KEYCLOAK, "useradmin1"));
    private final PrivilegedAccountSource database = () -> List.of(observed(AccountSystem.POSTGRESQL, "corebank"));

    @Test
    void testsEverySourceTogether() {
        PrivilegedAccountControl control = control(List.of());

        Examination examination = control.examine();

        assertThat(control.definition().id()).hasToString("ITGC-AR-02");
        assertThat(control.definition().basis()).isEqualTo("privileged-accounts " + register.version());
        assertThat(examination.population().size()).isEqualTo(2);
        assertThat(examination.findings()).isEmpty();
        assertThat(examination.evidence()).extracting(EvidenceLine::kind).containsOnly("PRIVILEGED_ACCOUNT");
    }

    /** Whoever the realm does not know, such as the master realm's administrator, stays an id. */
    @Test
    void theReportShowsWhoGaveWhomARole() {
        RoleChange change = new RoleChange("event-1", Instant.parse("2026-12-25T06:00:00Z"),
                RoleChange.Kind.GRANTED, "id-of-the-master-admin", "id-1", Set.of("USER_ADMIN", "AUDIT_READ"));

        List<EvidenceLine> changes = control(List.of(change)).examine().evidence().stream()
                .filter(line -> RoleChange.ROLE_CHANGE.equals(line.kind())).toList();

        assertThat(changes).singleElement().satisfies(line -> {
            assertThat(line.item().subject()).isEqualTo(ADMIN.subject());
            assertThat(line.item().facts()).containsEntry("changedBy", "id-of-the-master-admin")
                    .containsEntry("change", "GRANTED").containsEntry("roles", "AUDIT_READ USER_ADMIN")
                    .containsEntry("at", "2026-12-25T06:00:00Z");
        });
    }

    private PrivilegedAccountControl control(List<RoleChange> changes) {
        return new PrivilegedAccountControl(register, List.of(realm, database), () -> changes,
                () -> List.of(ADMIN));
    }

    private static DeclaredAccount declared(AccountSystem system, String account) {
        return new DeclaredAccount(system, account, "an owner", "a reason", Set.of("USER_ADMIN", "SUPERUSER"));
    }

    private static PrivilegedAccount observed(AccountSystem system, String account) {
        return new PrivilegedAccount(system, new Subject(system + ":" + account, account), true,
                Set.of("USER_ADMIN"), Map.of());
    }
}
