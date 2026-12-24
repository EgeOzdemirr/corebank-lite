package io.github.egeozdemirr.corebank.itgc.domain.privileged;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** ITGC-AR-02's test of what exists against what is declared. */
class PrivilegedAccountRegisterTest {

    private static final DeclaredAccount SUPERUSER = new DeclaredAccount(AccountSystem.POSTGRESQL, "corebank",
            "IT operations", "administration only", Set.of("SUPERUSER"));
    private static final DeclaredAccount MASTER = new DeclaredAccount(AccountSystem.KEYCLOAK_MASTER, "root",
            "IT operations", "the way back in", Set.of());

    private final PrivilegedAccountRegister register = new PrivilegedAccountRegister(List.of(SUPERUSER, MASTER));

    @Test
    void aDeclaredAccountIsReportedWithItsOwnerAndReason() {
        Examination examination = register.examine(List.of(observed("corebank", "SUPERUSER")));

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.population().size()).isOne();
        assertThat(lineOf(examination, "corebank").item().facts())
                .containsEntry("owner", "IT operations").containsEntry("justification", "administration only")
                .containsEntry("privileges", "SUPERUSER").containsEntry("observed", "true")
                .containsEntry("ownDatabases", "corebank");
    }

    /** The report says which account nobody could look at; it is neither tested nor a finding. */
    @Test
    void anAccountNobodyCanSee_isShownAsDeclaredOnly() {
        Examination examination = register.examine(List.of(observed("corebank", "SUPERUSER")));

        assertThat(lineOf(examination, "root").item().facts()).containsEntry("observed", "false")
                .containsEntry("owner", "IT operations").doesNotContainKey("enabled");
        assertThat(examination.population().items()).noneMatch(item -> "root".equals(item.subject().name()));
    }

    @Test
    void anUndeclaredAccount_isAFindingWithoutAnOwner() {
        PrivilegedAccount forgotten = observed("forgotten", "CONNECT_TO_OWN_DATABASE");

        Examination examination = register.examine(List.of(observed("corebank", "SUPERUSER"), forgotten));

        assertThat(examination.findings()).containsExactly(new Finding(
                PrivilegedAccountRegister.UNDECLARED_ACCOUNT, forgotten.subject(), "POSTGRESQL"));
        assertThat(lineOf(examination, "forgotten").item().facts()).doesNotContainKey("owner");
    }

    /** The name alone declares nothing: the same login in another system is another account. */
    @Test
    void aDeclarationCountsForItsSystemOnly() {
        PrivilegedAccount sameName = new PrivilegedAccount(AccountSystem.KEYCLOAK, new Subject("id", "corebank"),
                true, Set.of("SUPERUSER"), Map.of());

        assertThat(register.examine(List.of(observed("corebank", "SUPERUSER"), sameName)).findings())
                .extracting(Finding::code).containsExactly(PrivilegedAccountRegister.UNDECLARED_ACCOUNT);
    }

    @Test
    void everyPrivilegeBeyondTheDeclaration_isAFinding() {
        PrivilegedAccount grown = observed("corebank", "SUPERUSER", "REPLICATION", "CREATE_ROLE");

        assertThat(register.examine(List.of(grown)).findings()).containsExactly(
                new Finding(PrivilegedAccountRegister.UNDECLARED_PRIVILEGE, grown.subject(), "CREATE_ROLE"),
                new Finding(PrivilegedAccountRegister.UNDECLARED_PRIVILEGE, grown.subject(), "REPLICATION"));
    }

    @Test
    void aDeclaredAccountThatIsGone_isAFinding() {
        assertThat(register.examine(List.of()).findings()).singleElement().satisfies(finding -> {
            assertThat(finding.code()).isEqualTo(PrivilegedAccountRegister.DECLARED_ACCOUNT_MISSING);
            assertThat(finding.subject().name()).isEqualTo("corebank");
        });
    }

    @Test
    void theVersionChangesWithEveryDeclaration_butNotWithTheirOrder() {
        DeclaredAccount otherOwner = new DeclaredAccount(SUPERUSER.system(), SUPERUSER.account(), "somebody else",
                SUPERUSER.justification(), SUPERUSER.privileges());

        assertThat(register.version()).hasSize(12)
                .isEqualTo(new PrivilegedAccountRegister(List.of(MASTER, SUPERUSER)).version())
                .isNotEqualTo(new PrivilegedAccountRegister(List.of(otherOwner, MASTER)).version());
    }

    @Test
    void aDeclarationWithoutOwnerOrReason_andOneMadeTwice_areRefused() {
        Set<String> none = Set.of();
        List<DeclaredAccount> twice = List.of(MASTER, MASTER);

        assertThatThrownBy(() -> new DeclaredAccount(AccountSystem.KEYCLOAK, "a", " ", "reason", none))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DeclaredAccount(AccountSystem.KEYCLOAK, "a", "owner", null, none))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PrivilegedAccountRegister(twice)).isInstanceOf(IllegalArgumentException.class);
    }

    private static PrivilegedAccount observed(String role, String... privileges) {
        return new PrivilegedAccount(AccountSystem.POSTGRESQL, new Subject("postgresql:" + role, role), true,
                Set.of(privileges), Map.of("ownDatabases", role));
    }

    private static EvidenceLine lineOf(Examination examination, String account) {
        return examination.evidence().stream().filter(line -> account.equals(line.item().subject().name()))
                .findFirst().orElseThrow();
    }
}
