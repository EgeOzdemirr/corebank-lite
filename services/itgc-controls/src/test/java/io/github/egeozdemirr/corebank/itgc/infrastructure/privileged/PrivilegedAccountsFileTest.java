package io.github.egeozdemirr.corebank.itgc.infrastructure.privileged;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.privileged.AccountSystem;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.DeclaredAccount;
import io.github.egeozdemirr.corebank.itgc.support.YamlSettings;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** privileged-accounts.yml as the service reads it, against the settings that must fit it. */
class PrivilegedAccountsFileTest {

    private static final String SERVICE_ACCOUNT_PREFIX = "service-account-";

    private final List<DeclaredAccount> declared = YamlSettings
            .bind("privileged-accounts.yml", "corebank.itgc.privileged-accounts", PrivilegedAccountsProperties.class)
            .accounts().stream()
            .map(PrivilegedAccountsProperties.Declaration::toDomain).toList();

    @Test
    void everyAccountHasAnOwnerAndAReason() {
        assertThat(declared).hasSizeGreaterThan(10)
                .allSatisfy(account -> assertThat(account.owner()).isNotBlank());
    }

    /** ADR-0029: the superuser is for administration only and no service uses it. */
    @Test
    void theSuperuserIsDeclaredForAdministrationOnly() {
        assertThat(declared).filteredOn(account -> account.privileges().contains("SUPERUSER")).singleElement()
                .satisfies(account -> assertThat(account.justification())
                        .contains("administration only").contains("no service uses it"));
    }

    @Test
    void everyOtherLoginRoleReachesItsOwnDatabaseOnly() {
        assertThat(declared).filteredOn(account -> account.system() == AccountSystem.POSTGRESQL)
                .filteredOn(account -> !account.privileges().contains("SUPERUSER"))
                .hasSize(7)
                .allSatisfy(account -> assertThat(account.privileges())
                        .isEqualTo(Set.of("CONNECT_TO_OWN_DATABASE")));
    }

    /** Keycloak lists no service accounts: one declared here but not asked for would look as if it were gone. */
    @Test
    void theDeclaredServiceAccountsAreTheOnesAskedFor() {
        List<String> askedFor = List.of(YamlSettings.bind("application.yml",
                "corebank.itgc.keycloak.service-clients", String[].class));

        assertThat(declared).filteredOn(account -> account.account().startsWith(SERVICE_ACCOUNT_PREFIX))
                .extracting(account -> account.account().substring(SERVICE_ACCOUNT_PREFIX.length()))
                .containsExactlyInAnyOrderElementsOf(askedFor);
    }
}
