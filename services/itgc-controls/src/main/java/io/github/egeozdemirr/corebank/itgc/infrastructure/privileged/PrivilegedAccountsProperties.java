package io.github.egeozdemirr.corebank.itgc.infrastructure.privileged;

import io.github.egeozdemirr.corebank.itgc.domain.privileged.AccountSystem;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.DeclaredAccount;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.PrivilegedAccountRegister;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** The declared accounts as privileged-accounts.yml writes them; the domain checks them when they are read. */
@ConfigurationProperties("corebank.itgc.privileged-accounts")
record PrivilegedAccountsProperties(List<Declaration> accounts) {

    PrivilegedAccountsProperties {
        accounts = List.copyOf(accounts);
    }

    PrivilegedAccountRegister toRegister() {
        return new PrivilegedAccountRegister(accounts.stream().map(Declaration::toDomain).toList());
    }

    record Declaration(AccountSystem system, String account, String owner, String justification,
                       Set<String> privileges) {

        Declaration {
            privileges = Set.copyOf(privileges);
        }

        DeclaredAccount toDomain() {
            return new DeclaredAccount(system, account, owner, justification, privileges);
        }
    }
}
